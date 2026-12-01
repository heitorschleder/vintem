import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:vintem_wallet/api/models.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

StatementLine line({
  required int seq,
  String kind = 'PIX_SENT',
  String title = 'Pix sent',
  String? counterparty = 'Bruno Souza',
  Direction direction = Direction.outgoing,
  int amount = 1000,
  int balanceAfter = 149000,
  DateTime? at,
}) => StatementLine(
  seq: seq,
  kind: kind,
  title: title,
  counterpartyName: counterparty,
  direction: direction,
  amountMinor: amount,
  balanceAfterMinor: balanceAfter,
  createdAt: (at ?? DateTime.now()).toUtc(),
);

void main() {
  late FakeGateway gateway;
  setUp(() => gateway = FakeGateway());

  testWidgets('shows a loading state, then name, sandbox label and balance', (tester) async {
    final me = Completer<Me>();
    gateway.onMe = () => me.future;
    await pumpApp(tester, gateway, settle: false);

    expect(find.bySemanticsLabel('Loading account'), findsOneWidget);

    me.complete(sampleMe);
    await tester.pumpAndSettle();

    expect(find.text('Ana Lima'), findsOneWidget);
    expect(find.text('Sandbox'), findsOneWidget);
    expect(find.text('R\$ 1.500,00'), findsOneWidget);
  });

  testWidgets('an empty statement explains what will appear', (tester) async {
    await pumpApp(tester, gateway);
    expect(find.text('No movements yet. Pix you send or receive appears here.'), findsOneWidget);
  });

  testWidgets('statement rows carry sign, direction and counterparty in text', (tester) async {
    final now = DateTime.now();
    gateway.onStatement = (_) async => StatementPage(
      items: [
        line(seq: 3, amount: 1000, at: now),
        line(
          seq: 2,
          kind: 'PIX_RECEIVED',
          title: 'Pix received',
          counterparty: 'Bruno Souza',
          direction: Direction.incoming,
          amount: 2550,
          balanceAfter: 150000,
          at: now,
        ),
        line(
          seq: 1,
          kind: 'OTHER',
          title: 'Sample opening deposit',
          counterparty: null,
          direction: Direction.incoming,
          amount: 147450,
          balanceAfter: 147450,
          at: now.subtract(const Duration(days: 1)),
        ),
      ],
      nextBefore: null,
    );
    await pumpApp(tester, gateway);

    expect(find.text('Today'), findsOneWidget);
    expect(find.text('Yesterday'), findsOneWidget);
    expect(find.text('Pix sent'), findsOneWidget);
    expect(find.text('− R\$ 10,00'), findsOneWidget);
    expect(find.text('+ R\$ 25,50'), findsOneWidget);
    expect(find.text('Sample opening deposit'), findsOneWidget);
    expect(find.text('Bruno Souza'), findsNWidgets(2));
    expect(find.bySemanticsLabel(RegExp(r'^Pix sent, Pix sent, Bruno Souza, money out, R\$ 10,00')), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'^Pix received, Pix received, Bruno Souza, money in, R\$ 25,50')), findsOneWidget);
  });

  testWidgets('transfers still processing are listed above the statement, in words', (tester) async {
    gateway.onPendingTransfers = () async => [sampleTransfer(4000, status: 'PENDING')];
    gateway.onStatement = (_) async =>
        StatementPage(items: [line(seq: 1, title: 'Older line', counterparty: null)], nextBefore: null);
    await pumpApp(tester, gateway);

    expect(gateway.calls, contains('pendingTransfers'));
    expect(find.text('Processing'), findsWidgets);
    expect(find.text('− R\$ 40,00'), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'^Pix sent, Pix to Bruno Souza, processing, money out, R\$ 40,00')), findsOneWidget);
    expect(tester.getTopLeft(find.text('− R\$ 40,00')).dy, lessThan(tester.getTopLeft(find.text('Statement')).dy));
  });

  testWidgets('no processing section without pending transfers', (tester) async {
    await pumpApp(tester, gateway);
    expect(find.text('Processing'), findsNothing);
  });

  testWidgets('amounts use tabular figures and are right-aligned', (tester) async {
    gateway.onStatement = (_) async => StatementPage(items: [line(seq: 1)], nextBefore: null);
    await pumpApp(tester, gateway);

    final amount = tester.widget<Text>(find.text('− R\$ 10,00'));
    expect(amount.style?.fontFeatures, contains(const FontFeature.tabularFigures()));
    final rowRight = tester.getTopRight(find.bySemanticsLabel(RegExp(r'^Pix sent'))).dx;
    expect(tester.getTopRight(find.text('− R\$ 10,00')).dx, closeTo(rowRight - 16, 1));
  });

  testWidgets('load more fetches the next page with the cursor', (tester) async {
    gateway.onStatement = (before) async => before == null
        ? StatementPage(items: [line(seq: 9)], nextBefore: 9)
        : StatementPage(
            items: [line(seq: 4, title: 'Older line', counterparty: null, kind: 'OTHER')],
            nextBefore: null,
          );
    await pumpApp(tester, gateway);

    await tester.scrollUntilVisible(button('Load more'), 100);
    await tester.tap(button('Load more'));
    await tester.pumpAndSettle();

    expect(gateway.statementCursors, [null, 9]);
    expect(find.text('Older line'), findsOneWidget);
    expect(button('Load more'), findsNothing);
  });

  testWidgets('a failed load shows the error and retries', (tester) async {
    var attempts = 0;
    gateway.onMe = () async {
      attempts++;
      if (attempts == 1) throw problem(503, 'ledger-unavailable');
      return sampleMe;
    };
    await pumpApp(tester, gateway);

    expect(find.text('The ledger is not responding. Try again in a moment.'), findsOneWidget);
    await tester.tap(button('Try again'));
    await tester.pumpAndSettle();

    expect(find.text('R\$ 1.500,00'), findsOneWidget);
  });

  testWidgets('pull to refresh reloads balance and statement', (tester) async {
    await pumpApp(tester, gateway);
    gateway.onMe = () async => const Me(name: 'Ana Lima', balanceMinor: 140000, pixKeys: []);

    await tester.fling(find.text('Balance'), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();

    expect(find.text('R\$ 1.400,00'), findsOneWidget);
  });

  testWidgets('sign out revokes the session and returns to sign in', (tester) async {
    await pumpApp(tester, gateway);

    await tester.tap(button('Sign out'));
    await tester.pumpAndSettle();

    expect(gateway.calls, contains('signOut'));
    expect(button('Sign in'), findsOneWidget);
    expect(find.text('Your session ended. Sign in again.'), findsNothing);
  });

  testWidgets('a 401 ends the session and explains why on sign in', (tester) async {
    gateway.onMe = () async => throw problem(401, 'unauthenticated');
    await pumpApp(tester, gateway);

    expect(button('Sign in'), findsOneWidget);
    expect(find.text('Your session ended. Sign in again.'), findsOneWidget);
  });

  testWidgets('on a wide window the app bar lines up with the content column', (tester) async {
    await pumpApp(tester, gateway, size: desktop);

    const columnLeft = (1440 - 560) / 2;
    const columnRight = columnLeft + 560;
    expect(tester.getTopLeft(find.text('Ana Lima')).dx, columnLeft);
    // The button's own padding keeps its label just inside the column.
    expect(
      tester.getTopRight(find.text('Sign out')).dx,
      inInclusiveRange(columnRight - UrdumeTokens.space4, columnRight),
    );
    expect(tester.getTopLeft(find.text('Balance')).dx, columnLeft + UrdumeTokens.space4);
  });

  for (final size in [phone, desktop]) {
    testWidgets('long names fit at ${size.width.toInt()} px', (tester) async {
      gateway.onSignIn = (_, _) async =>
          const SignInResult(token: 't', holderName: 'Maria Aparecida dos Santos Albuquerque de Oliveira');
      gateway.onStatement = (_) async => StatementPage(
        items: [
          line(seq: 1, counterparty: 'Estabelecimento Comercial com Nome Muito Longo Limitada', amount: 123456789),
        ],
        nextBefore: null,
      );
      await pumpApp(tester, gateway, size: size);

      expect(tester.takeException(), isNull);
      expect(tester.getSize(find.bySemanticsLabel(RegExp(r'^Pix sent'))).width, lessThanOrEqualTo(560));
    });
  }
}
