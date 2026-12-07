import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/api/problem.dart';
import 'package:vintem_wallet/api/wallet_api.dart';

http.Response jsonResponse(Object body, int status, {Map<String, String> headers = const {}}) =>
    http.Response(jsonEncode(body), status, headers: {'content-type': 'application/json', ...headers});

http.Response problem(int status, String slug,
        {String detail = 'detail', Map<String, Object?> extra = const {}, Map<String, String> headers = const {}}) =>
    http.Response(
      jsonEncode({'type': 'https://vintem.dev/problems/$slug', 'title': slug, 'status': status, 'detail': detail, ...extra}),
      status,
      headers: {'content-type': 'application/problem+json', ...headers},
    );

const transferJson = {
  'id': '0b6f1c1e-0000-4000-8000-000000000001',
  'status': 'COMPLETED',
  'amountMinor': 1234,
  'currency': 'BRL',
  'description': 'Lunch',
  'recipient': {'name': 'Bruno Souza', 'maskedDocument': '***.444.777-**', 'key': 'bruno.souza@example.com'},
  'createdAt': '2026-11-29T12:00:00Z',
  'completedAt': '2026-11-29T12:00:01Z',
};

void main() {
  late List<http.Request> requests;

  WalletApi apiWith(Future<http.Response> Function(http.Request) handler, {String? token = 'vw_token'}) {
    requests = [];
    return WalletApi('http://wallet.test', MockClient((request) {
      requests.add(request);
      return handler(request);
    }), () => token);
  }

  test('signIn posts the credentials without a bearer token', () async {
    final api = apiWith((_) async => jsonResponse({
          'token': 'vw_abc',
          'expiresAt': '2026-11-30T00:00:00Z',
          'holder': {'id': 'h1', 'name': 'Ana Lima'},
        }, 201), token: null);

    final result = await api.signIn('52998224725', 'vintem-sandbox');

    expect(result.token, 'vw_abc');
    expect(result.holderName, 'Ana Lima');
    final request = requests.single;
    expect(request.method, 'POST');
    expect(request.url.toString(), 'http://wallet.test/sessions');
    expect(request.headers.containsKey('authorization'), isFalse);
    expect(jsonDecode(request.body), {'document': '52998224725', 'password': 'vintem-sandbox'});
  });

  test('authenticated calls send the bearer token', () async {
    final api = apiWith((_) async => jsonResponse({
          'id': 'h1',
          'name': 'Ana Lima',
          'document': '52998224725',
          'balanceMinor': 150000,
          'currency': 'BRL',
          'pixKeys': [
            {'key': 'ana.lima@example.com', 'type': 'EMAIL'},
          ],
        }, 200));

    final me = await api.me();

    expect(requests.single.headers['authorization'], 'Bearer vw_token');
    expect(me.balanceMinor, 150000);
    expect(me.pixKeys.single.type, 'EMAIL');
  });

  test('signOut deletes the current session', () async {
    final api = apiWith((_) async => http.Response('', 204));
    await api.signOut();
    expect(requests.single.method, 'DELETE');
    expect(requests.single.url.path, '/sessions/current');
  });

  test('statement parses lines and passes the paging cursor', () async {
    final api = apiWith((_) async => jsonResponse({
          'items': [
            {
              'seq': 7,
              'entryId': 'e1',
              'kind': 'PIX_SENT',
              'title': 'Pix sent',
              'counterpartyName': 'Bruno Souza',
              'direction': 'OUT',
              'amountMinor': 1000,
              'balanceAfterMinor': 149000,
              'createdAt': '2026-11-29T12:00:00Z',
            },
          ],
          'nextBefore': 7,
        }, 200));

    final page = await api.statement(before: 12);

    expect(requests.single.url.path, '/me/statement');
    expect(requests.single.url.queryParameters, {'before': '12', 'limit': '20'});
    final line = page.items.single;
    expect(line.direction, Direction.outgoing);
    expect(line.counterpartyName, 'Bruno Souza');
    expect(line.createdAt, DateTime.utc(2026, 11, 29, 12));
    expect(page.nextBefore, 7);
  });

  test('lookupKey encodes the key as one path segment', () async {
    final api = apiWith((_) async => jsonResponse(
        {'key': '+5521987650002', 'type': 'PHONE', 'name': 'Bruno Souza', 'maskedDocument': '***.444.777-**'}, 200));

    final owner = await api.lookupKey('+5521987650002');

    expect(requests.single.url.toString(), 'http://wallet.test/pix/keys/%2B5521987650002');
    expect(owner.key, '+5521987650002');
    expect(owner.type, 'PHONE');
    expect(owner.recipient.name, 'Bruno Souza');
    expect(owner.recipient.maskedDocument, '***.444.777-**');
  });

  test('transfer sends the Idempotency-Key header and the body', () async {
    final api = apiWith((_) async => jsonResponse(transferJson, 201));

    final transfer = await api.transfer(
      key: 'bruno.souza@example.com',
      amountMinor: 1234,
      description: 'Lunch',
      idempotencyKey: 'idem-1',
    );

    final request = requests.single;
    expect(request.headers['idempotency-key'], 'idem-1');
    expect(request.headers['authorization'], 'Bearer vw_token');
    expect(jsonDecode(request.body), {'key': 'bruno.souza@example.com', 'amountMinor': 1234, 'description': 'Lunch'});
    expect(transfer.status, 'COMPLETED');
    expect(transfer.recipient.name, 'Bruno Souza');
    expect(transfer.completedAt, DateTime.utc(2026, 11, 29, 12, 0, 1));
  });

  test('transfer omits an empty description and accepts a 200 replay', () async {
    final api = apiWith((_) async => jsonResponse(transferJson, 200, headers: {'idempotent-replayed': 'true'}));

    await api.transfer(key: 'k', amountMinor: 1, description: '', idempotencyKey: 'idem-1');

    expect(jsonDecode(requests.single.body), {'key': 'k', 'amountMinor': 1});
  });

  test('createCode and readCode round trip the JSON', () async {
    final api = apiWith((request) async => request.url.path == '/pix/codes'
        ? jsonResponse({'copyPaste': '000201abc', 'key': '3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60'}, 201)
        : jsonResponse({
            'kind': 'TRANSFER',
            'key': 'ana.lima@example.com',
            'amountMinor': 500,
            'recipient': {'name': 'Ana Lima', 'maskedDocument': '***.982.247-**'},
          }, 200));

    final code = await api.createCode(amountMinor: 500);
    expect(jsonDecode(requests.last.body), {'amountMinor': 500});
    expect(code.copyPaste, '000201abc');

    await api.createCode();
    expect(jsonDecode(requests.last.body), <String, Object?>{});

    final read = await api.readCode('000201abc');
    expect(requests.last.url.path, '/pix/codes/read');
    expect(jsonDecode(requests.last.body), {'copyPaste': '000201abc'});
    expect(read.amountMinor, 500);
    expect(read.isCharge, isFalse);
    expect(read.recipient!.name, 'Ana Lima');
  });

  test('readCode parses a merchant charge', () async {
    final api = apiWith((_) async => jsonResponse({
          'kind': 'CHARGE',
          'key': '7d9f0335-8dcc-4054-9bf9-0dbd61d36906',
          'amountMinor': 4590,
          'recipient': null,
          'charge': {
            'txid': 'Nyw3Wx9DVu9XSLnZ71lwu1bvv',
            'merchantName': 'Padaria Central (sample)',
            'amountMinor': 4590,
            'status': 'PENDING',
            'expiresAt': '2026-12-07T13:20:11.643552Z',
          },
        }, 200));

    final read = await api.readCode('000201');

    expect(read.isCharge, isTrue);
    expect(read.recipient, isNull);
    expect(read.charge!.merchantName, 'Padaria Central (sample)');
    expect(read.charge!.amountMinor, 4590);
    expect(read.charge!.payable, isTrue);
    expect(read.charge!.expiresAt, DateTime.utc(2026, 12, 7, 13, 20, 11, 643, 552));
  });

  test('payCharge sends the Idempotency-Key and the code', () async {
    final api = apiWith((_) async => jsonResponse({
          'id': '66da99f9-6dc8-4fd8-a6fc-cc1c1abf13e7',
          'status': 'COMPLETED',
          'txid': 'Nyw3Wx9DVu9XSLnZ71lwu1bvv',
          'paymentId': '4b4c71cd-6cab-460c-be8b-43f67ad58c17',
          'merchantName': 'Padaria Central (sample)',
          'amountMinor': 4590,
          'currency': 'BRL',
          'createdAt': '2026-12-07T12:50:14.008968Z',
          'completedAt': '2026-12-07T12:50:14.903670Z',
        }, 201));

    final paid = await api.payCharge(copyPaste: '000201abc', idempotencyKey: 'k-1');

    expect(requests.single.method, 'POST');
    expect(requests.single.url.path, '/pix/charge-payments');
    expect(requests.single.headers['Idempotency-Key'], 'k-1');
    expect(jsonDecode(requests.single.body), {'copyPaste': '000201abc'});
    expect(paid.status, 'COMPLETED');
    expect(paid.merchantName, 'Padaria Central (sample)');
    expect(paid.amountMinor, 4590);
    expect(paid.completedAt, isNotNull);
  });

  test('readCode accepts a code without an amount', () async {
    final api = apiWith((_) async => jsonResponse({
          'kind': 'TRANSFER',
          'key': 'k',
          'amountMinor': null,
          'recipient': {'name': 'Ana Lima', 'maskedDocument': '***.982.247-**'},
        }, 200));
    expect((await api.readCode('000201')).amountMinor, isNull);
  });

  test('pendingTransfers lists the holder\'s PENDING transfers', () async {
    final api = apiWith((_) async => jsonResponse({
          'items': [
            {...transferJson, 'status': 'PENDING', 'completedAt': null},
          ],
        }, 200));

    final pending = await api.pendingTransfers();

    expect(requests.single.method, 'GET');
    expect(requests.single.url.path, '/pix/transfers');
    expect(requests.single.url.queryParameters, {'status': 'PENDING'});
    expect(pending.single.status, 'PENDING');
    expect(pending.single.recipient.name, 'Bruno Souza');
    expect(pending.single.completedAt, isNull);
  });

  test('problem responses become ApiProblem with slug, detail and Retry-After', () async {
    final api = apiWith((_) async => problem(429, 'too-many-attempts', detail: 'Locked', headers: {'retry-after': '840'}));

    final error = await api.signIn('1', '2').then<Object?>((_) => null, onError: (Object e) => e);

    expect(error, isA<ApiProblem>());
    final p = error as ApiProblem;
    expect(p.status, 429);
    expect(p.slug, 'too-many-attempts');
    expect(p.detail, 'Locked');
    expect(p.retryAfter, const Duration(seconds: 840));
  });

  test('limit-exceeded carries the limit the service sent', () async {
    final api = apiWith((_) async => problem(422, 'limit-exceeded', extra: {'maxAmountMinor': 300000}));

    final error = await api.me().then<Object?>((_) => null, onError: (Object e) => e);

    expect((error as ApiProblem).maxAmountMinor, 300000);
    expect(error.message, 'The limit per Pix is R\$ 3.000,00.');
  });

  test('limit-exceeded without the limit falls back to the sandbox limit', () {
    expect(const ApiProblem(status: 422, slug: 'limit-exceeded').message, 'The limit per Pix is R\$ 5.000,00.');
  });

  test('an unknown problem does not show the service detail', () {
    const p = ApiProblem(status: 422, slug: 'something-new', detail: 'internal wording');
    expect(p.message, 'Something went wrong (HTTP 422). Try again.');
  });

  test('401 surfaces as status 401', () async {
    final api = apiWith((_) async => problem(401, 'unauthenticated'));
    expect(
      api.me(),
      throwsA(isA<ApiProblem>().having((p) => p.status, 'status', 401).having((p) => p.slug, 'slug', 'unauthenticated')),
    );
  });

  test('a non-JSON error body still yields a problem', () async {
    final api = apiWith((_) async => http.Response('Bad Gateway', 502));
    expect(api.me(), throwsA(isA<ApiProblem>().having((p) => p.status, 'status', 502).having((p) => p.slug, 'slug', 'unknown')));
  });

  test('network failure becomes ApiProblem.offline', () async {
    final api = apiWith((_) async => throw http.ClientException('Connection refused'));
    expect(api.me(), throwsA(isA<ApiProblem>().having((p) => p.isOffline, 'isOffline', true)));
  });
}
