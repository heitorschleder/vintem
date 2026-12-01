import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:vintem_wallet/screens/receive_screen.dart';
import 'package:vintem_wallet/screens/send_screen.dart';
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

  /// Widgets on the tab that is showing (the others stay built, offstage).
  Finder shown(Finder finder) => finder.hitTestable();

  Future<void> openTab(WidgetTester tester, String label) async {
    await tester.tap(find.descendant(of: find.byType(NavigationBar), matching: find.text(label)));
    await tester.pumpAndSettle();
  }

  testWidgets('shows a loading state, then name, sandbox label and the balance card', (tester) async {
    final me = Completer<Me>();
    gateway.onMe = () => me.future;
    await pumpApp(tester, gateway, settle: false);

    expect(find.bySemanticsLabel('Loading account'), findsOneWidget);

    me.complete(sampleMe);
    await tester.pumpAndSettle();

    expect(find.text('Ana Lima'), findsWidgets);
    expect(find.text('Sandbox'), findsOneWidget);
    expect(find.byType(BalanceCard), findsOneWidget);
    expect(find.bySemanticsLabel('Balance, R\$ 1.500,00'), findsOneWidget);
  });

  testWidgets('home has four quick actions with button semantics', (tester) async {
    await pumpApp(tester, gateway);

    final actions = tester.widgetList<QuickAction>(find.byType(QuickAction)).map((a) => a.label);
    expect(actions, ['Send Pix', 'Receive', 'My keys', 'Statement']);
    for (final label in actions) {
      expect(tester.getSemantics(find.widgetWithText(QuickAction, label)), matchesSemantics(label: label, isButton: true, hasEnabledState: true, isEnabled: true, hasTapAction: true, isFocusable: true, hasFocusAction: true));
    }
  });

  testWidgets('Send Pix opens the send flow and Receive the receive screen', (tester) async {
    await pumpApp(tester, gateway);

    await tester.tap(find.widgetWithText(QuickAction, 'Send Pix'));
    await tester.pumpAndSettle();
    expect(find.byType(SendScreen), findsOneWidget);
    await tester.pageBack();
    await tester.pumpAndSettle();

    await tester.tap(find.widgetWithText(QuickAction, 'Receive'));
    await tester.pumpAndSettle();
    expect(find.byType(ReceiveScreen), findsOneWidget);
  });

  testWidgets('the Statement and My keys quick actions switch tabs', (tester) async {
    await pumpApp(tester, gateway);

    await tester.tap(find.widgetWithText(QuickAction, 'Statement'));
    await tester.pumpAndSettle();
    expect(tester.widget<NavigationBar>(find.byType(NavigationBar)).selectedIndex, 1);

    await openTab(tester, 'Home');
    await tester.tap(find.widgetWithText(QuickAction, 'My keys'));
    await tester.pumpAndSettle();
    expect(tester.widget<NavigationBar>(find.byType(NavigationBar)).selectedIndex, 2);
    expect(shown(find.text('Your Pix keys')), findsOneWidget);
  });

  testWidgets('an empty account explains what will appear, on home and on the statement', (tester) async {
    await pumpApp(tester, gateway);
    expect(shown(find.text('No movements yet')), findsOneWidget);
    expect(shown(find.text('Pix you send or receive appears here.')), findsOneWidget);
    expect(shown(button('Receive Pix')), findsOneWidget);

    await openTab(tester, 'Statement');
    expect(shown(find.text('No movements yet')), findsOneWidget);
  });

  testWidgets('home shows the five newest movements and links to the full statement', (tester) async {
    final now = DateTime.now();
    gateway.onStatement = (_) async => StatementPage(
          items: [for (var i = 7; i > 0; i--) line(seq: i, title: 'Line $i', counterparty: null, at: now)],
          nextBefore: null,
        );
    await pumpApp(tester, gateway);

    expect(shown(find.text('Recent activity')), findsOneWidget);
    expect(shown(find.textContaining(RegExp(r'^Line \d$'))), findsNWidgets(5));
    expect(shown(find.text('Line 2')), findsNothing);

    await tester.scrollUntilVisible(button('See full statement'), 100);
    await tester.tap(button('See full statement'));
    await tester.pumpAndSettle();
    expect(tester.widget<NavigationBar>(find.byType(NavigationBar)).selectedIndex, 1);
    expect(find.descendant(of: find.byKey(const ValueKey('statement-tab')), matching: find.text('Line 1')), findsOneWidget);
  });

  testWidgets('statement rows carry sign, direction and counterparty in text', (tester) async {
    final now = DateTime.now();
    gateway.onStatement = (_) async => StatementPage(items: [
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
        ], nextBefore: null);
    await pumpApp(tester, gateway);
    await openTab(tester, 'Statement');

    expect(shown(find.text('Today')), findsOneWidget);
    expect(shown(find.text('Yesterday')), findsOneWidget);
    expect(shown(find.text('− R\$ 10,00')), findsOneWidget);
    expect(shown(find.text('+ R\$ 25,50')), findsOneWidget);
    expect(shown(find.text('Sample opening deposit')), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'^Pix sent, Pix sent, Bruno Souza, money out, R\$ 10,00')), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'^Pix received, Pix received, Bruno Souza, money in, R\$ 25,50')), findsOneWidget);
  });

  testWidgets('transfers still processing are listed above recent activity, in words', (tester) async {
    gateway.onPendingTransfers = () async => [sampleTransfer(4000, status: 'PENDING')];
    gateway.onStatement = (_) async => StatementPage(items: [line(seq: 1, title: 'Older line', counterparty: null)], nextBefore: null);
    await pumpApp(tester, gateway);

    expect(gateway.calls, contains('pendingTransfers'));
    expect(shown(find.text('Processing')), findsWidgets);
    expect(shown(find.text('− R\$ 40,00')), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'^Pix sent, Pix to Bruno Souza, processing, money out, R\$ 40,00')), findsOneWidget);
    expect(
      tester.getTopLeft(find.text('− R\$ 40,00')).dy,
      lessThan(tester.getTopLeft(shown(find.text('Recent activity'))).dy),
    );
  });

  testWidgets('no processing section without pending transfers', (tester) async {
    await pumpApp(tester, gateway);
    expect(find.text('Processing'), findsNothing);
  });

  testWidgets('amounts use tabular figures', (tester) async {
    gateway.onStatement = (_) async => StatementPage(items: [line(seq: 1)], nextBefore: null);
    await pumpApp(tester, gateway);

    final amount = tester.widget<Text>(shown(find.text('− R\$ 10,00')));
    expect(amount.style?.fontFeatures, contains(const FontFeature.tabularFigures()));
  });

  testWidgets('load more fetches the next page with the cursor, and pages survive a tab switch', (tester) async {
    gateway.onStatement = (before) async => before == null
        ? StatementPage(items: [line(seq: 9)], nextBefore: 9)
        : StatementPage(items: [line(seq: 4, title: 'Older line', counterparty: null, kind: 'OTHER')], nextBefore: null);
    await pumpApp(tester, gateway);
    await openTab(tester, 'Statement');

    await tester.scrollUntilVisible(shown(button('Load more')), 100);
    await tester.tap(shown(button('Load more')));
    await tester.pumpAndSettle();
    expect(shown(find.text('Older line')), findsOneWidget);
    expect(button('Load more'), findsNothing);

    await openTab(tester, 'Home');
    await openTab(tester, 'Statement');
    expect(gateway.statementCursors, [null, 9]);
    expect(shown(find.text('Older line')), findsOneWidget);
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

    expect(find.bySemanticsLabel('Balance, R\$ 1.500,00'), findsOneWidget);
  });

  testWidgets('pull to refresh reloads balance and statement', (tester) async {
    await pumpApp(tester, gateway);
    gateway.onMe = () async => const Me(name: 'Ana Lima', balanceMinor: 140000, pixKeys: []);

    await tester.fling(find.byType(BalanceCard), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();

    expect(find.bySemanticsLabel('Balance, R\$ 1.400,00'), findsOneWidget);
  });

  testWidgets('a 401 on a statement refresh ends the session and returns to sign in', (tester) async {
    gateway.onStatement = (_) async => StatementPage(items: [line(seq: 1)], nextBefore: null);
    await pumpApp(tester, gateway);
    await openTab(tester, 'Statement');
    gateway.onStatement = (_) async => throw problem(401, 'unauthenticated');

    await tester.fling(shown(find.text('Today')), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();

    expect(button('Sign in'), findsOneWidget);
    expect(find.text('Your session ended. Sign in again.'), findsOneWidget);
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

  testWidgets('a phone gets a bottom navigation bar with icons', (tester) async {
    await pumpApp(tester, gateway);

    expect(find.byType(NavigationBar), findsOneWidget);
    expect(find.byType(NavigationRail), findsNothing);
    for (final icon in [LucideIcons.house, LucideIcons.receipt_text, LucideIcons.key_round]) {
      expect(find.descendant(of: find.byType(NavigationBar), matching: find.byIcon(icon)), findsOneWidget);
    }
  });

  testWidgets('on a wide window a rail navigates and the app bar lines up with the content column', (tester) async {
    await pumpApp(tester, gateway, size: desktop);

    expect(find.byType(NavigationBar), findsNothing);
    final railRight = tester.getTopRight(find.byType(NavigationRail)).dx + 1; // plus the divider
    final columnLeft = railRight + (1440 - railRight - 560) / 2;
    final columnRight = columnLeft + 560;
    expect(tester.getTopLeft(find.byType(BalanceCard)).dx, closeTo(columnLeft, 1));
    expect(tester.getTopRight(find.text('Sign out')).dx, inInclusiveRange(columnRight - UrdumeTokens.space4 - 1, columnRight + 1));

    await tester.tap(find.descendant(of: find.byType(NavigationRail), matching: find.text('Statement')));
    await tester.pumpAndSettle();
    expect(tester.widget<NavigationRail>(find.byType(NavigationRail)).selectedIndex, 1);
  });

  for (final size in [phone, desktop]) {
    testWidgets('long names fit at ${size.width.toInt()} px', (tester) async {
      gateway.onSignIn = (_, _) async =>
          const SignInResult(token: 't', holderName: 'Maria Aparecida dos Santos Albuquerque de Oliveira');
      gateway.onStatement = (_) async => StatementPage(items: [
            line(seq: 1, counterparty: 'Estabelecimento Comercial com Nome Muito Longo Limitada', amount: 123456789),
          ], nextBefore: null);
      await pumpApp(tester, gateway, size: size);

      expect(tester.takeException(), isNull);
      expect(tester.getSize(find.bySemanticsLabel(RegExp(r'^Pix sent')).first).width, lessThanOrEqualTo(560));
    });
  }
}
