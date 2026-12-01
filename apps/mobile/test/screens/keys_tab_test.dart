import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/screens/receive_screen.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

void main() {
  late FakeGateway gateway;
  setUp(() => gateway = FakeGateway());

  Finder onKeysTab(Finder finder) => find.descendant(of: find.byKey(const ValueKey('keys-tab')), matching: finder);

  Future<void> openKeys(WidgetTester tester) async {
    await pumpApp(tester, gateway);
    await tester.tap(find.descendant(of: find.byType(NavigationBar), matching: find.text('Keys')));
    await tester.pumpAndSettle();
  }

  testWidgets('shows the holder and one row per key, with an icon per type', (tester) async {
    await openKeys(tester);

    expect(onKeysTab(find.byType(UrdumeAvatar)), findsOneWidget);
    expect(onKeysTab(find.text('Ana Lima')), findsOneWidget);
    expect(onKeysTab(find.text('Your Pix keys')), findsOneWidget);
    expect(onKeysTab(find.text('ana.lima@example.com')), findsOneWidget);
    expect(onKeysTab(find.text(anaRandomKey)), findsOneWidget);
    expect(onKeysTab(find.byIcon(LucideIcons.mail)), findsOneWidget);
    expect(onKeysTab(find.byIcon(LucideIcons.key_round)), findsOneWidget);
  });

  testWidgets('copy writes the key to the clipboard and confirms', (tester) async {
    final copied = captureClipboard(tester);
    await openKeys(tester);

    await tester.tap(onKeysTab(find.byTooltip('Copy Email key')));
    await tester.pump();

    expect(copied, ['ana.lima@example.com']);
    expect(find.text('Email key copied.'), findsOneWidget);
  });

  testWidgets('"Receive with a code" opens the receive screen', (tester) async {
    await openKeys(tester);

    await tester.tap(onKeysTab(button('Receive with a code')));
    await tester.pumpAndSettle();

    expect(find.byType(ReceiveScreen), findsOneWidget);
  });

  testWidgets('an account without keys says so and offers a code', (tester) async {
    gateway.onMe = () async => const Me(name: 'Ana Lima', balanceMinor: 0, pixKeys: []);
    await openKeys(tester);

    expect(onKeysTab(find.text('No Pix keys')), findsOneWidget);
    expect(
      onKeysTab(find.text(
          'This sample account has no Pix keys, so others cannot send to it by key. Create a code to receive.')),
      findsOneWidget,
    );
    expect(onKeysTab(button('Receive with a code')), findsOneWidget);
  });
}
