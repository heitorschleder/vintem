import 'dart:async';

import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/api/problem.dart';
import 'package:vintem_wallet/api/wallet_api.dart';

/// Scriptable [WalletGateway] for widget tests. Each handler defaults to a
/// sensible sample answer; tests override the ones they care about and read
/// the recorded calls.
class FakeGateway implements WalletGateway {
  Future<SignInResult> Function(String document, String password) onSignIn =
      (_, _) async => const SignInResult(token: 'vw_test', holderName: 'Ana Lima');
  Future<void> Function() onSignOut = () async {};
  Future<Me> Function() onMe = () async => sampleMe;
  Future<StatementPage> Function(int? before) onStatement =
      (_) async => const StatementPage(items: [], nextBefore: null);
  Future<KeyOwner> Function(String key) onLookupKey =
      (key) async => KeyOwner(key: key.trim(), type: 'EMAIL', recipient: bruno);
  Future<Transfer> Function(TransferCall call) onTransfer = (call) async => sampleTransfer(call.amountMinor);
  Future<PixCode> Function(int? amountMinor) onCreateCode =
      (_) async => const PixCode(copyPaste: '00020126580014br.gov.bcb.pix', key: anaRandomKey);
  Future<List<Transfer>> Function() onPendingTransfers = () async => const [];
  Future<CodeRead> Function(String copyPaste) onReadCode =
      (_) async => const CodeRead(key: 'bruno.souza@example.com', amountMinor: null, recipient: bruno);

  final List<String> calls = [];
  final List<TransferCall> transfers = [];
  final List<int?> statementCursors = [];
  final List<int?> codeAmounts = [];

  @override
  Future<SignInResult> signIn(String document, String password) {
    calls.add('signIn');
    return onSignIn(document, password);
  }

  @override
  Future<void> signOut() {
    calls.add('signOut');
    return onSignOut();
  }

  @override
  Future<Me> me() {
    calls.add('me');
    return onMe();
  }

  @override
  Future<StatementPage> statement({int? before}) {
    calls.add('statement');
    statementCursors.add(before);
    return onStatement(before);
  }

  @override
  Future<List<Transfer>> pendingTransfers() {
    calls.add('pendingTransfers');
    return onPendingTransfers();
  }

  @override
  Future<KeyOwner> lookupKey(String key) {
    calls.add('lookupKey:$key');
    return onLookupKey(key);
  }

  @override
  Future<Transfer> transfer({
    required String key,
    required int amountMinor,
    required String description,
    required String idempotencyKey,
  }) {
    final call = TransferCall(key, amountMinor, description, idempotencyKey);
    transfers.add(call);
    return onTransfer(call);
  }

  @override
  Future<PixCode> createCode({int? amountMinor}) {
    codeAmounts.add(amountMinor);
    return onCreateCode(amountMinor);
  }

  @override
  Future<CodeRead> readCode(String copyPaste) {
    calls.add('readCode');
    return onReadCode(copyPaste);
  }
}

class TransferCall {
  const TransferCall(this.key, this.amountMinor, this.description, this.idempotencyKey);
  final String key;
  final int amountMinor;
  final String description;
  final String idempotencyKey;
}

const anaRandomKey = '3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60';
const bruno = Recipient(name: 'Bruno Souza', maskedDocument: '***.444.777-**');

const sampleMe = Me(name: 'Ana Lima', balanceMinor: 150000, pixKeys: [
  PixKey(key: 'ana.lima@example.com', type: 'EMAIL'),
  PixKey(key: '+5511987650001', type: 'PHONE'),
  PixKey(key: '52998224725', type: 'CPF'),
  PixKey(key: anaRandomKey, type: 'RANDOM'),
]);

Transfer sampleTransfer(int amountMinor, {String status = 'COMPLETED'}) => Transfer(
      id: '0b6f1c1e-0000-4000-8000-000000000001',
      status: status,
      amountMinor: amountMinor,
      description: null,
      recipient: bruno,
      recipientKey: 'bruno.souza@example.com',
      createdAt: DateTime.utc(2026, 11, 29, 15, 4),
      completedAt: status == 'COMPLETED' ? DateTime.utc(2026, 11, 29, 15, 4, 1) : null,
    );

ApiProblem problem(int status, String slug, {String? detail, Duration? retryAfter, int? maxAmountMinor}) =>
    ApiProblem(status: status, slug: slug, detail: detail, retryAfter: retryAfter, maxAmountMinor: maxAmountMinor);

/// Problems as `services/wallet` sends them, with its own (developer-facing)
/// detail text, so tests catch a screen that shows the detail verbatim.
final limitExceeded = problem(422, 'limit-exceeded',
    detail: 'a single Pix transfer can move at most 500000 minor units', maxAmountMinor: 500000);
final selfTransfer = problem(422, 'self-transfer', detail: 'the Pix key belongs to your own account');
final idempotencyConflict = problem(409, 'idempotency-conflict',
    detail: 'idempotency key 0b6f1c1e-0000-4000-8000-00000000000a was already used with a different request');
final transferRejected = problem(422, 'transfer-rejected', detail: 'the ledger refused this transfer; no money moved');
final amountValidation = problem(422, 'validation', detail: 'amountMinor must be greater than 0');
