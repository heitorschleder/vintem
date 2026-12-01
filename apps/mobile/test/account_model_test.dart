import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:vintem_wallet/account_model.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/session.dart';

import 'fake_gateway.dart';

StatementLine _line(int seq) => StatementLine(
      seq: seq,
      kind: 'OTHER',
      title: 'Line $seq',
      counterpartyName: null,
      direction: Direction.incoming,
      amountMinor: 100,
      balanceAfterMinor: 100,
      createdAt: DateTime.utc(2026, 11, 30),
    );

void main() {
  late FakeGateway gateway;
  late AccountModel account;

  setUp(() async {
    gateway = FakeGateway();
    final session = Session(gateway);
    await session.signIn('52998224725', 'vintem-sandbox');
    account = AccountModel(session);
  });

  test('a page that arrives after a refresh is dropped, so no pages go missing', () async {
    gateway.onStatement = (before) async => StatementPage(items: [_line(9)], nextBefore: 9);
    await account.load();

    final olderPage = Completer<StatementPage>();
    gateway.onStatement = (before) => before == null
        ? Future.value(StatementPage(items: [_line(10), _line(9)], nextBefore: 9))
        : olderPage.future;
    final more = account.loadMore();
    await account.load();
    olderPage.complete(StatementPage(items: [_line(4)], nextBefore: null));
    await more;

    expect(account.lines.map((l) => l.seq), [10, 9]);
    expect(account.nextBefore, 9);
    expect(account.loadingMore, isFalse);
  });

  test('of two overlapping loads, the newer one wins', () async {
    final first = Completer<Me>();
    var calls = 0;
    gateway.onMe = () {
      calls++;
      return calls == 1 ? first.future : Future.value(const Me(name: 'Ana Lima', balanceMinor: 100, pixKeys: []));
    };
    final older = account.load();
    await account.load();
    first.complete(const Me(name: 'Ana Lima', balanceMinor: 999, pixKeys: []));
    await older;

    expect(account.me!.balanceMinor, 100);
  });
}
