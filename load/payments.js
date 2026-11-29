// Load test for the payments API: a merchant's mix of card payments, Pix charges and reads.
// Run with: docker compose --profile load run --rm k6   (RATE, DURATION and RAMP override the defaults)
import http from 'k6/http';
import { check } from 'k6';
import { Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8411';
const API_KEY = __ENV.API_KEY || 'vk_test_SamplePadariaCentralSandbox00001'; // seeded sandbox merchant
const RATE = Number(__ENV.RATE || 50); // iterations per second
const DURATION = __ENV.DURATION || '2m';
const RAMP = __ENV.RAMP || '30s';

// Share of retried requests (same Idempotency-Key) answered with the first response, not a new payment.
const replayed = new Rate('idempotent_replays_ok');

export const options = {
  scenarios: {
    merchant: {
      executor: 'ramping-arrival-rate',
      startRate: 1,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: 300,
      stages: [
        { target: RATE, duration: RAMP },
        { target: RATE, duration: DURATION },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<250'],
    checks: ['rate>0.99'],
    idempotent_replays_ok: ['rate==1'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

function headers(idempotencyKey) {
  const h = { Authorization: `Bearer ${API_KEY}`, 'Content-Type': 'application/json' };
  if (idempotencyKey) {
    h['Idempotency-Key'] = idempotencyKey;
  }
  return { headers: h };
}

function key(prefix) {
  return `k6-${prefix}-${__VU}-${__ITER}-${Date.now()}-${Math.floor(Math.random() * 1e9)}`;
}

// Random 16-digit Luhn-valid number starting with 4. The sandbox declines numbers ending in 0005
// or 0051, so those are skipped; random numbers also keep the per-card velocity rule quiet.
function cardNumber() {
  for (;;) {
    const digits = [4];
    for (let i = 0; i < 14; i++) digits.push(Math.floor(Math.random() * 10));
    let sum = 0;
    for (let i = 0; i < 15; i++) {
      let d = digits[14 - i];
      if (i % 2 === 0) {
        d *= 2;
        if (d > 9) d -= 9;
      }
      sum += d;
    }
    digits.push((10 - (sum % 10)) % 10);
    const number = digits.join('');
    if (!number.endsWith('0005') && !number.endsWith('0051')) return number;
  }
}

// R$ 1,00 to R$ 300,00: below the high-amount rule (R$ 5.000,00).
function amount() {
  return 100 + Math.floor(Math.random() * 29901);
}

function cardBody() {
  return JSON.stringify({
    amountMinor: amount(),
    currency: 'BRL',
    description: 'Load test order',
    card: { number: cardNumber(), expMonth: 12, expYear: 2030, cvc: '123', holderName: 'Load Test' },
  });
}

function cardAndCapture() {
  const auth = http.post(`${BASE_URL}/payments/card`, cardBody(), {
    ...headers(key('card')),
    tags: { name: 'POST /payments/card' },
  });
  if (!check(auth, { 'card authorized': (r) => r.status === 201 && r.json('status') === 'AUTHORIZED' })) return;
  const capture = http.post(`${BASE_URL}/payments/${auth.json('id')}/capture`, null, {
    ...headers(key('capture')),
    tags: { name: 'POST /payments/{id}/capture' },
  });
  check(capture, { 'card captured': (r) => r.status === 200 && r.json('status') === 'CAPTURED' });
}

function pixChargeAndPay() {
  const body = JSON.stringify({ amountMinor: amount(), currency: 'BRL', description: 'Load test order' });
  const charge = http.post(`${BASE_URL}/payments/pix`, body, {
    ...headers(key('pix')),
    tags: { name: 'POST /payments/pix' },
  });
  if (!check(charge, { 'pix charge created': (r) => r.status === 201 && r.json('status') === 'PENDING' })) return;
  const pay = http.post(`${BASE_URL}/sandbox/pix/${charge.json('pix.txid')}/pay`, null, {
    tags: { name: 'POST /sandbox/pix/{txid}/pay' },
  });
  check(pay, { 'pix paid': (r) => r.status === 200 });
}

function listPayments() {
  const list = http.get(`${BASE_URL}/payments?limit=20`, { ...headers(), tags: { name: 'GET /payments' } });
  // Empty on a fresh database until the first payment exists, so only the shape is checked.
  check(list, { 'payments listed': (r) => r.status === 200 && Array.isArray(r.json('data')) });
}

// A client that times out and retries with the same key gets the first response back (same status,
// same payment) marked Idempotent-Replayed, and no second payment is made.
function retriedCardPayment() {
  const k = key('retry');
  const body = cardBody();
  const params = { ...headers(k), tags: { name: 'POST /payments/card (retry)' } };
  const first = http.post(`${BASE_URL}/payments/card`, body, params);
  const retry = http.post(`${BASE_URL}/payments/card`, body, params);
  const ok =
    first.status === 201 &&
    retry.status === 201 &&
    retry.headers['Idempotent-Replayed'] === 'true' &&
    retry.json('id') === first.json('id');
  replayed.add(ok);
  check(retry, { 'retry replayed the first payment': () => ok });
}

export default function () {
  const roll = Math.random();
  if (roll < 0.6) cardAndCapture();
  else if (roll < 0.85) pixChargeAndPay();
  else if (roll < 0.95) listPayments();
  else retriedCardPayment();
}
