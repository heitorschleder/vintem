import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

Finder get codeField => find.widgetWithText(TextField, 'Pix key or copy-and-paste code');

/// Signs in, opens Send Pix and pastes a merchant's charge code.
Future<void> openCharge(WidgetTester tester, FakeGateway gateway, {Size size = phone}) async {
  await pumpApp(tester, gateway, size: size);
  await tester.tap(quickAction('Send Pix'));
  await tester.pumpAndSettle();
  await tester.enterText(codeField, chargeCode);
  await tester.tap(button('Continue'));
  await tester.pumpAndSettle();
}

void main() {
  late FakeGateway gateway;
  setUp(() {
    gateway = FakeGateway()..onReadCode = (_) async => chargeRead();
  });

  testWidgets('a merchant charge shows the merchant and the fixed amount', (tester) async {
    await openCharge(tester, gateway);

    expect(find.text('Pay Pix charge'), findsOneWidget);
    expect(find.text(sampleMerchant), findsOneWidget);
    expect(find.text('R\$ 45,90'), findsOneWidget);
    expect(find.text('Set by the merchant'), findsOneWidget);
    expect(find.bySemanticsLabel('Step 2 of 3: Amount'), findsOneWidget);
    expect(button('Pay $sampleMerchant'), findsOneWidget);
  });

  testWidgets('paying sends the code once and shows the receipt', (tester) async {
    await openCharge(tester, gateway);

    await tester.tap(button('Pay $sampleMerchant'));
    await tester.pumpAndSettle();

    final call = gateway.chargePayments.single;
    expect(call.copyPaste, chargeCode);
    expect(call.idempotencyKey, matches(RegExp(r'^[0-9a-f-]{36}$')));
    expect(find.bySemanticsLabel('Step 3 of 3: Receipt'), findsOneWidget);
    expect(find.text('Pix paid'), findsOneWidget);
    expect(find.text(sampleMerchant), findsOneWidget);
    expect(find.text('R\$ 45,90'), findsOneWidget);
    expect(find.text('66da99f9-6dc8-4fd8-a6fc-cc1c1abf13e7'), findsOneWidget);

    await tester.tap(button('Done'));
    await tester.pumpAndSettle();
    expect(find.text('Pix paid'), findsNothing);
  });

  testWidgets('double tap pays once', (tester) async {
    final answer = Completer<void>();
    gateway.onPayCharge = (_) async {
      await answer.future;
      return sampleChargePayment();
    };
    await openCharge(tester, gateway);

    await tester.tap(button('Pay $sampleMerchant'));
    await tester.pump();
    await tester.tap(find.byType(FilledButton));
    await tester.pump();

    expect(gateway.chargePayments, hasLength(1));
    expect(find.text('Paying…'), findsOneWidget);
    answer.complete();
    await tester.pumpAndSettle();
  });

  testWidgets('after a 503 the retry reuses the idempotency key', (tester) async {
    var attempt = 0;
    gateway.onPayCharge = (_) async {
      attempt++;
      if (attempt == 1) throw problem(503, 'payments-unavailable', retryAfter: const Duration(seconds: 2));
      return sampleChargePayment();
    };
    await openCharge(tester, gateway);

    await tester.tap(button('Pay $sampleMerchant'));
    await tester.pumpAndSettle();

    expect(find.text('The payment is not confirmed yet. Try again; it will not be paid twice.'), findsOneWidget);
    await tester.tap(button('Try again'));
    await tester.pumpAndSettle();

    expect(gateway.chargePayments.map((c) => c.idempotencyKey).toSet(), hasLength(1));
    expect(find.text('Pix paid'), findsOneWidget);
  });

  testWidgets('leaving an unconfirmed payment asks first', (tester) async {
    gateway.onPayCharge = (_) async => throw problem(503, 'payments-unavailable');
    await openCharge(tester, gateway);
    await tester.tap(button('Pay $sampleMerchant'));
    await tester.pumpAndSettle();

    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();

    expect(find.text('Leave without confirmation?'), findsOneWidget);
  });

  testWidgets('not enough balance is explained and the holder can try again', (tester) async {
    gateway.onPayCharge = (_) async => throw problem(422, 'insufficient-balance', detail: 'the wallet balance does not cover this charge');
    await openCharge(tester, gateway);

    await tester.tap(button('Pay $sampleMerchant'));
    await tester.pumpAndSettle();

    expect(find.text('Not enough balance.'), findsOneWidget);
    expect(tester.widget<FilledButton>(find.byType(FilledButton)).onPressed, isNotNull);
  });

  testWidgets('a charge paid in the meantime cannot be paid again', (tester) async {
    gateway.onPayCharge = (_) async => throw problem(409, 'charge-already-paid');
    await openCharge(tester, gateway);

    await tester.tap(button('Pay $sampleMerchant'));
    await tester.pumpAndSettle();

    expect(find.text('This charge is already paid.'), findsOneWidget);
    expect(tester.widget<FilledButton>(find.byType(FilledButton)).onPressed, isNull);
  });

  testWidgets('an expired charge is explained and cannot be paid', (tester) async {
    gateway.onReadCode = (_) async => chargeRead(status: 'EXPIRED');
    await openCharge(tester, gateway);

    expect(find.text('This charge has expired. Ask the merchant for a new code.'), findsOneWidget);
    expect(tester.widget<FilledButton>(find.byType(FilledButton)).onPressed, isNull);
  });

  testWidgets('an already paid charge is explained when read', (tester) async {
    gateway.onReadCode = (_) async => chargeRead(status: 'PAID');
    await openCharge(tester, gateway);

    expect(find.text('This charge is already paid.'), findsOneWidget);
    expect(tester.widget<FilledButton>(find.byType(FilledButton)).onPressed, isNull);
  });

  testWidgets('a charge code no merchant has is reported inline', (tester) async {
    gateway.onReadCode = (_) async => throw problem(404, 'charge-not-found');
    await pumpApp(tester, gateway);
    await tester.tap(quickAction('Send Pix'));
    await tester.pumpAndSettle();

    await tester.enterText(codeField, chargeCode);
    await tester.tap(button('Continue'));
    await tester.pumpAndSettle();

    expect(find.text('No Vintém merchant has a charge with this code.'), findsOneWidget);
  });

  testWidgets('the confirm screen fits a desktop browser', (tester) async {
    await openCharge(tester, gateway, size: desktop);

    expect(find.text(sampleMerchant), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
