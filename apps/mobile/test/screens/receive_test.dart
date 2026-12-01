import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/screens/receive_screen.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

Future<void> openReceive(WidgetTester tester, FakeGateway gateway, {Size size = phone}) async {
  await pumpApp(tester, gateway, size: size);
  await tester.tap(quickAction('Receive'));
  await tester.pumpAndSettle();
}

void main() {
  late FakeGateway gateway;
  setUp(() => gateway = FakeGateway());

  testWidgets('lists the holder keys with their types', (tester) async {
    await openReceive(tester, gateway);

    for (final label in ['Email', 'Phone', 'CPF', 'Random key']) {
      expect(find.text(label), findsOneWidget);
    }
    expect(find.text('ana.lima@example.com'), findsOneWidget);
    expect(find.text(anaRandomKey), findsOneWidget);
  });

  testWidgets('copy writes the key to the clipboard and confirms', (tester) async {
    final copied = captureClipboard(tester);
    await openReceive(tester, gateway);

    await tester.tap(find.descendant(of: find.byType(ReceiveScreen), matching: find.byTooltip('Copy Email key')));
    await tester.pump();

    expect(copied, ['ana.lima@example.com']);
    expect(find.text('Email key copied.'), findsOneWidget);
  });

  testWidgets('the random key is named once, not "Random key key"', (tester) async {
    final copied = captureClipboard(tester);
    await openReceive(tester, gateway);

    await tester.tap(find.descendant(of: find.byType(ReceiveScreen), matching: find.byTooltip('Copy Random key')));
    await tester.pump();

    expect(copied, [anaRandomKey]);
    expect(find.text('Random key copied.'), findsOneWidget);
  });

  testWidgets('a new code is scrolled into view on a phone', (tester) async {
    final copied = captureClipboard(tester);
    await openReceive(tester, gateway);

    await tester.tap(button('Create code'));
    await tester.pumpAndSettle();

    final copy = find.bySemanticsLabel('Copy Pix code');
    expect(tester.getBottomLeft(copy).dy, lessThanOrEqualTo(phone.height));
    await tester.tap(copy);
    expect(copied, ['00020126580014br.gov.bcb.pix']);
  });

  testWidgets('create code without an amount shows a QR and the copy-paste text', (tester) async {
    final copied = captureClipboard(tester);
    await openReceive(tester, gateway);

    await tester.tap(button('Create code'));
    await tester.pumpAndSettle();

    expect(gateway.codeAmounts, [null]);
    expect(find.byType(QrImageView), findsOneWidget);
    expect(find.text('00020126580014br.gov.bcb.pix'), findsOneWidget);
    expect(find.text('Any amount'), findsOneWidget);

    // The amount TextField has its own Scrollable, so name the page's. The
    // button is already built (inside the cache extent), so scrollUntilVisible
    // only calls ensureVisible, which needs a frame to apply.
    await tester.scrollUntilVisible(
      find.bySemanticsLabel('Copy Pix code'),
      100,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.pump();
    await tester.tap(find.bySemanticsLabel('Copy Pix code'));
    await tester.pump();
    expect(copied, ['00020126580014br.gov.bcb.pix']);
  });

  testWidgets('create code with an amount sends it', (tester) async {
    await openReceive(tester, gateway);

    await tester.enterText(find.widgetWithText(TextField, 'Amount (optional)'), '2500');
    await tester.tap(button('Create code'));
    await tester.pumpAndSettle();

    expect(gateway.codeAmounts, [2500]);
    expect(find.text('R\$ 25,00'), findsOneWidget);
  });

  testWidgets('create is disabled while in flight and errors are shown', (tester) async {
    final pending = Completer<PixCode>();
    gateway.onCreateCode = (_) => pending.future;
    await openReceive(tester, gateway);

    await tester.tap(button('Create code'));
    await tester.pump();
    expect(isEnabled(tester, button('Creating…')), isFalse);

    pending.completeError(amountValidation);
    await tester.pumpAndSettle();
    expect(find.text('Some details are not valid. Check them and try again.'), findsOneWidget);
    expect(find.textContaining('amountMinor'), findsNothing);
    expect(find.byType(QrImageView), findsNothing);
  });

  for (final size in [phone, desktop]) {
    testWidgets('fits at ${size.width.toInt()} px with a code shown', (tester) async {
      await openReceive(tester, gateway, size: size);
      await tester.tap(button('Create code'));
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    });
  }
}
