import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import 'models.dart';
import 'problem.dart';

/// Everything the app asks of the wallet service. Screens depend on this, so
/// widget tests can swap in a fake.
abstract interface class WalletGateway {
  Future<SignInResult> signIn(String document, String password);
  Future<void> signOut();
  Future<Me> me();
  Future<StatementPage> statement({int? before});
  Future<KeyOwner> lookupKey(String key);

  /// The holder's own transfers the wallet has not confirmed yet, newest first.
  Future<List<Transfer>> pendingTransfers();
  Future<Transfer> transfer({
    required String key,
    required int amountMinor,
    required String description,
    required String idempotencyKey,
  });
  Future<PixCode> createCode({int? amountMinor});
  Future<CodeRead> readCode(String copyPaste);

  /// Pays a merchant's charge (a code [readCode] reported as `CHARGE`). The
  /// amount is the charge's.
  Future<ChargePayment> payCharge({required String copyPaste, required String idempotencyKey});
}

/// HTTP client for `services/wallet`. Every call except [signIn] sends the
/// bearer token returned by [tokenGetter]. Non-2xx responses throw
/// [ApiProblem]; transport failures throw [ApiProblem.offline].
class WalletApi implements WalletGateway {
  WalletApi(String baseUrl, this._client, this._tokenGetter) : _base = baseUrl.replaceFirst(RegExp(r'/+$'), '');

  static const statementPageSize = 20;
  static const _timeout = Duration(seconds: 15);

  final String _base;
  final http.Client _client;
  final String? Function() _tokenGetter;

  @override
  Future<SignInResult> signIn(String document, String password) async => SignInResult.fromJson(
        await _send('POST', '/sessions', body: {'document': document, 'password': password}, authenticated: false)
            as Json,
      );

  @override
  Future<void> signOut() => _send('DELETE', '/sessions/current');

  @override
  Future<Me> me() async => Me.fromJson(await _send('GET', '/me') as Json);

  @override
  Future<StatementPage> statement({int? before}) async => StatementPage.fromJson(
        await _send('GET', '/me/statement', query: {
          if (before != null) 'before': '$before',
          'limit': '$statementPageSize',
        }) as Json,
      );

  @override
  Future<List<Transfer>> pendingTransfers() async {
    final json = await _send('GET', '/pix/transfers', query: {'status': 'PENDING'}) as Json;
    return [for (final t in json['items'] as List<Object?>) Transfer.fromJson(t as Json)];
  }

  @override
  Future<KeyOwner> lookupKey(String key) async =>
      KeyOwner.fromJson(await _send('GET', '/pix/keys/${Uri.encodeComponent(key)}') as Json);

  @override
  Future<Transfer> transfer({
    required String key,
    required int amountMinor,
    required String description,
    required String idempotencyKey,
  }) async =>
      Transfer.fromJson(await _send(
        'POST',
        '/pix/transfers',
        headers: {'Idempotency-Key': idempotencyKey},
        body: {'key': key, 'amountMinor': amountMinor, if (description.isNotEmpty) 'description': description},
      ) as Json);

  @override
  Future<PixCode> createCode({int? amountMinor}) async => PixCode.fromJson(
        await _send('POST', '/pix/codes', body: {if (amountMinor != null) 'amountMinor': amountMinor}) as Json,
      );

  @override
  Future<CodeRead> readCode(String copyPaste) async =>
      CodeRead.fromJson(await _send('POST', '/pix/codes/read', body: {'copyPaste': copyPaste}) as Json);

  @override
  Future<ChargePayment> payCharge({required String copyPaste, required String idempotencyKey}) async =>
      ChargePayment.fromJson(await _send(
        'POST',
        '/pix/charge-payments',
        headers: {'Idempotency-Key': idempotencyKey},
        body: {'copyPaste': copyPaste},
      ) as Json);

  /// Sends one request and returns the decoded JSON body (null when empty).
  Future<Object?> _send(
    String method,
    String path, {
    Map<String, String>? query,
    Map<String, String> headers = const {},
    Object? body,
    bool authenticated = true,
  }) async {
    final uri = Uri.parse('$_base$path').replace(queryParameters: query);
    final request = http.Request(method, uri)..headers['Accept'] = 'application/json';
    request.headers.addAll(headers);
    if (authenticated) {
      final token = _tokenGetter();
      if (token != null) request.headers['Authorization'] = 'Bearer $token';
    }
    if (body != null) {
      request.headers['Content-Type'] = 'application/json';
      request.body = jsonEncode(body);
    }

    final http.Response response;
    try {
      response = await http.Response.fromStream(await _client.send(request).timeout(_timeout));
    } on http.ClientException {
      throw ApiProblem.offline;
    } on TimeoutException {
      throw ApiProblem.offline;
    }

    if (response.statusCode >= 200 && response.statusCode < 300) {
      return response.body.isEmpty ? null : jsonDecode(utf8.decode(response.bodyBytes));
    }
    throw _problem(response);
  }

  static ApiProblem _problem(http.Response response) {
    var slug = 'unknown';
    String? detail;
    int? maxAmountMinor;
    try {
      final json = jsonDecode(utf8.decode(response.bodyBytes));
      if (json is Json) {
        final type = json['type'];
        if (type is String && type.contains('/')) slug = type.substring(type.lastIndexOf('/') + 1);
        final d = json['detail'];
        if (d is String) detail = d;
        final max = json['maxAmountMinor'];
        if (max is int) maxAmountMinor = max;
      }
    } on FormatException {
      // Not a problem document (e.g. a proxy error page); keep slug 'unknown'.
    }
    final retryAfter = int.tryParse(response.headers['retry-after'] ?? '');
    return ApiProblem(
      status: response.statusCode,
      slug: slug,
      detail: detail,
      retryAfter: retryAfter == null ? null : Duration(seconds: retryAfter),
      maxAmountMinor: maxAmountMinor,
    );
  }
}
