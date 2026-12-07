package dev.vintem.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;

/**
 * Plays payments' wallet rail (ADR 0019) for wallet tests, with the same contract as
 * {@code WalletChargeService}: a successful pay posts one real journal entry to the in-JVM ledger
 * (DEBIT payer, CREDIT this stub's merchant account), a retry with the same reference replays it, and
 * another reference gets {@code charge-already-paid}. Pays are serialized, as payments' row lock does.
 * Payments' own tests prove the real behaviour; this keeps the wallet's tests to one JVM and one
 * Postgres.
 */
public final class StubPayments {

    public static final String TOKEN = "test-wallet-rail-token";

    public static final class Charge {
        final String txid;
        final UUID paymentId = UUID.randomUUID();
        final String merchantName;
        final long amountMinor;
        final Instant expiresAt;
        String status = "PENDING";
        String paidBy;
        UUID payerAccount;
        UUID ledgerEntryId;

        Charge(String txid, String merchantName, long amountMinor, Instant expiresAt) {
            this.txid = txid;
            this.merchantName = merchantName;
            this.amountMinor = amountMinor;
            this.expiresAt = expiresAt;
        }
    }

    private record Answer(int status, String slug) {}

    private final HttpServer server;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Charge> charges = new ConcurrentHashMap<>();
    private final Map<String, Answer> nextAnswers = new ConcurrentHashMap<>();
    private final AtomicInteger payCalls = new AtomicInteger();
    private final Supplier<String> ledgerUrl;
    private volatile boolean down;
    private volatile boolean loseNextPayResponse;
    private volatile boolean rejectToken;
    private UUID merchantAccount;

    StubPayments(Supplier<String> ledgerUrl) {
        this.ledgerUrl = ledgerUrl;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/wallet-rail/pix/charges/", this::handle);
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8));
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** A PENDING charge that expires in an hour. */
    public Charge charge(String merchantName, long amountMinor) {
        return charge(merchantName, amountMinor, Instant.now().plusSeconds(3600));
    }

    public Charge charge(String merchantName, long amountMinor, Instant expiresAt) {
        String txid = UUID.randomUUID().toString().replace("-", "").substring(0, 25);
        var charge = new Charge(txid, merchantName, amountMinor, expiresAt);
        charges.put(txid, charge);
        return charge;
    }

    public static String txid(Charge charge) {
        return charge.txid;
    }

    public String status(Charge charge) {
        return charge.status;
    }

    public UUID merchantAccount() {
        return merchant();
    }

    /** The next pay of this charge answers {@code status} with the problem {@code slug}, without paying. */
    public void answerNextPay(Charge charge, int status, String slug) {
        nextAnswers.put(charge.txid, new Answer(status, slug));
    }

    /** The next pay goes through, and its caller gets a 503 instead of the answer, like a timeout after the fact. */
    public void loseNextPayResponse() {
        loseNextPayResponse = true;
    }

    /** While set, every call answers 401, as payments does when the wallet's token is wrong. */
    public void rejectToken(boolean reject) {
        this.rejectToken = reject;
    }

    /** While down, every call answers 503. */
    public void down(boolean down) {
        this.down = down;
    }

    public int payCalls() {
        return payCalls.get();
    }

    public void reset() {
        down = false;
        loseNextPayResponse = false;
        rejectToken = false;
        nextAnswers.clear();
        payCalls.set(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (down) {
                problem(exchange, 503, "internal");
                return;
            }
            if (rejectToken || !TOKEN.equals(exchange.getRequestHeaders().getFirst("X-Wallet-Rail-Token"))) {
                problem(exchange, 401, "unauthenticated");
                return;
            }
            String[] path = exchange.getRequestURI().getPath().substring("/wallet-rail/pix/charges/".length()).split("/");
            Charge charge = charges.get(path[0]);
            if (charge == null) {
                problem(exchange, 404, "payment-not-found");
                return;
            }
            if (exchange.getRequestMethod().equals("GET")) {
                send(exchange, 200, view(charge, false));
                return;
            }
            payCalls.incrementAndGet();
            JsonNode body = json.readTree(exchange.getRequestBody());
            pay(exchange, charge, UUID.fromString(body.get("payerAccountId").asText()), body.get("payerReference").asText());
        }
    }

    private synchronized void pay(HttpExchange exchange, Charge charge, UUID payer, String reference) throws IOException {
        Answer forced = nextAnswers.remove(charge.txid);
        if (forced != null) {
            problem(exchange, forced.status(), forced.slug());
            return;
        }
        if (charge.paidBy != null) {
            if (charge.paidBy.equals(reference)) {
                send(exchange, 200, view(charge, true));
            } else {
                problem(exchange, 409, "charge-already-paid");
            }
            return;
        }
        if (!Instant.now().isBefore(charge.expiresAt)) {
            problem(exchange, 422, "pix-charge-expired");
            return;
        }
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", "stub-payments:" + charge.txid + ":" + reference);
        var entry = new TestRestTemplate().postForEntity(ledgerUrl.get() + "/journal-entries", new HttpEntity<>(Map.of(
                "description", "Pix payment from a Vintém wallet for payment " + charge.paymentId,
                "postings", List.of(
                        Map.of("accountId", payer, "direction", "DEBIT", "amountMinor", charge.amountMinor, "currency", "BRL"),
                        Map.of("accountId", merchant(), "direction", "CREDIT", "amountMinor", charge.amountMinor, "currency", "BRL"))),
                headers), JsonNode.class);
        if (entry.getStatusCode().value() == 422) {
            problem(exchange, 422, "insufficient-balance");
            return;
        }
        charge.status = "PAID";
        charge.paidBy = reference;
        charge.payerAccount = payer;
        charge.ledgerEntryId = UUID.fromString(entry.getBody().get("id").asText());
        if (loseNextPayResponse) {
            loseNextPayResponse = false;
            problem(exchange, 503, "internal");
            return;
        }
        send(exchange, 200, view(charge, true));
    }

    /**
     * The merchant refunds part or all of a paid charge, posted the way payments posts a refund of a
     * wallet-paid charge (ADR 0020): DEBIT merchant, CREDIT the payer's wallet, "Refund from <merchant>".
     */
    public void refund(Charge charge, long amountMinor) {
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", "stub-payments:refund:" + UUID.randomUUID());
        var entry = new TestRestTemplate().postForEntity(ledgerUrl.get() + "/journal-entries", new HttpEntity<>(Map.of(
                "description", "Refund from " + charge.merchantName,
                "postings", List.of(
                        Map.of("accountId", merchant(), "direction", "DEBIT", "amountMinor", amountMinor, "currency", "BRL"),
                        Map.of("accountId", charge.payerAccount, "direction", "CREDIT", "amountMinor", amountMinor, "currency", "BRL"))),
                headers), JsonNode.class);
        if (!entry.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("refund failed: " + entry.getBody());
        }
    }

    private synchronized UUID merchant() {
        if (merchantAccount == null) {
            JsonNode account = new TestRestTemplate().postForObject(ledgerUrl.get() + "/accounts", Map.of(
                    "code", "test:stub-merchant:" + UUID.randomUUID(), "name", "Stub merchant", "type", "LIABILITY",
                    "currency", "BRL"), JsonNode.class);
            merchantAccount = UUID.fromString(account.get("id").asText());
        }
        return merchantAccount;
    }

    private Map<String, Object> view(Charge charge, boolean paid) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("paymentId", charge.paymentId);
        view.put("txid", charge.txid);
        view.put("merchantName", charge.merchantName);
        view.put("amountMinor", charge.amountMinor);
        view.put("currency", "BRL");
        boolean expired = charge.paidBy == null && !Instant.now().isBefore(charge.expiresAt);
        view.put("status", expired ? "EXPIRED" : charge.status);
        if (paid) {
            view.put("ledgerEntryId", charge.ledgerEntryId);
        } else {
            view.put("expiresAt", charge.expiresAt.toString());
        }
        return view;
    }

    private void problem(HttpExchange exchange, int status, String slug) throws IOException {
        send(exchange, status, Map.of("type", "https://vintem.dev/problems/" + slug, "title", slug, "status", status,
                "detail", "stub: " + slug));
    }

    private void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = json.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", status >= 400 ? "application/problem+json" : "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
