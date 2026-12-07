import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/api/problem.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

Finder get amountField => find.widgetWithText(TextField, 'Amount');
Finder get descriptionField => find.widgetWithText(TextField, 'Description (optional)');

/// Signs in, opens Send Pix and continues with Bruno's email key.
Future<void> openConfirm(
  WidgetTester tester,
  FakeGateway gateway, {
  String input = 'bruno.souza@example.com',
  Size size = phone,
}) async {
  await pumpApp(tester, gateway, size: size);
  await tester.tap(quickAction('Send Pix'));
  await tester.pumpAndSettle();
  await tester.enterText(find.widgetWithText(TextField, 'Pix key or copy-and-paste code'), input);
  await tester.tap(button('Continue'));
  await tester.pumpAndSettle();
}

void main() {
  late FakeGateway gateway;
  setUp(() => gateway = FakeGateway());

  testWidgets('the button shows the amount and sends key, amount and description', (tester) async {
    await openConfirm(tester, gateway);

    await tester.enterText(amountField, '1234');
    await tester.enterText(descriptionField, 'Lunch');
    await tester.pump();
    await tester.tap(button('Send R\$ 12,34'));
    await tester.pumpAndSettle();

    final call = gateway.transfers.single;
    expect(call.key, 'bruno.souza@example.com');
    expect(call.amountMinor, 1234);
    expect(call.description, 'Lunch');
    expect(call.idempotencyKey, matches(RegExp(r'^[0-9a-f-]{36}$')));
  });

  testWidgets('an amount is required', (tester) async {
    await openConfirm(tester, gateway);

    await tester.tap(button('Send'));
    await tester.pump();

    expect(find.text('Enter an amount.'), findsOneWidget);
    expect(gateway.transfers, isEmpty);
  });

  testWidgets('a code with an amount prefills and locks it', (tester) async {
    gateway.onReadCode = (_) async =>
        const CodeRead(kind: 'TRANSFER', key: 'bruno.souza@example.com', amountMinor: 500, recipient: bruno);
    await openConfirm(tester, gateway, input: '000201code');

    final field = tester.widget<TextField>(amountField);
    expect(field.controller!.text, '5,00');
    expect(field.readOnly, isTrue);
    expect(field.decoration!.fillColor, UrdumePalette.vintem.surfaceMuted);
    expect(find.text('Set by the Pix code'), findsOneWidget);

    await tester.tap(button('Send R\$ 5,00'));
    await tester.pumpAndSettle();
    expect(gateway.transfers.single.amountMinor, 500);
  });

  testWidgets('a code without an amount leaves it editable', (tester) async {
    await openConfirm(tester, gateway, input: '000201code');
    expect(tester.widget<TextField>(amountField).readOnly, isFalse);
  });

  testWidgets('double tap sends one request and the button is disabled in flight', (tester) async {
    final pending = Completer<Transfer>();
    gateway.onTransfer = (_) => pending.future;
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();

    await tester.tap(button('Send R\$ 10,00'));
    await tester.tap(button('Send R\$ 10,00'), warnIfMissed: false);
    await tester.pump();

    expect(gateway.transfers, hasLength(1));
    expect(isEnabled(tester, button('Sending…')), isFalse);

    pending.complete(sampleTransfer(1000));
    await tester.pumpAndSettle();
    expect(gateway.transfers, hasLength(1));
  });

  testWidgets('after a 503 the retry reuses the idempotency key and locks the fields', (tester) async {
    var attempt = 0;
    gateway.onTransfer = (call) async {
      attempt++;
      if (attempt == 1) throw problem(503, 'ledger-unavailable', retryAfter: const Duration(seconds: 2));
      return sampleTransfer(call.amountMinor);
    };
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();

    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    expect(find.text('The transfer is not confirmed yet. Try again; it will not be sent twice.'), findsOneWidget);
    expect(tester.widget<TextField>(amountField).readOnly, isTrue);
    expect(tester.widget<TextField>(descriptionField).readOnly, isTrue);

    await tester.tap(button('Try again'));
    await tester.pumpAndSettle();

    expect(gateway.transfers, hasLength(2));
    expect(gateway.transfers[1].idempotencyKey, gateway.transfers[0].idempotencyKey);
    expect(find.text('Pix sent'), findsWidgets);
  });

  testWidgets('leaving an unconfirmed transfer asks first and can stay', (tester) async {
    gateway.onTransfer = (_) async => throw problem(503, 'ledger-unavailable');
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    await tester.pageBack();
    await tester.pumpAndSettle();

    expect(find.text('Leave without confirmation?'), findsOneWidget);
    expect(find.textContaining('may still complete'), findsOneWidget);
    await tester.tap(button('Stay'));
    await tester.pumpAndSettle();

    expect(find.text('Confirm Pix'), findsOneWidget);
    expect(button('Try again'), findsOneWidget);
  });

  testWidgets('leaving an unconfirmed transfer is allowed when the holder insists', (tester) async {
    gateway.onTransfer = (_) async => throw problem(503, 'ledger-unavailable');
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    await tester.pageBack();
    await tester.pumpAndSettle();
    await tester.tap(button('Leave'));
    await tester.pumpAndSettle();

    expect(find.text('Confirm Pix'), findsNothing);
    expect(find.text('Send Pix'), findsWidgets);
  });

  testWidgets('the leave dialog keeps a readable width on desktop', (tester) async {
    gateway.onTransfer = (_) async => throw problem(503, 'ledger-unavailable');
    await openConfirm(tester, gateway, size: desktop);
    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    await tester.pageBack();
    await tester.pumpAndSettle();

    final surface = find.descendant(of: find.byType(AlertDialog), matching: find.byType(Material)).first;
    expect(tester.getSize(surface).width, lessThanOrEqualTo(UrdumeTokens.dialogMax));
  });

  testWidgets('leaving while a send is in flight asks first', (tester) async {
    final pending = Completer<Transfer>();
    gateway.onTransfer = (_) => pending.future;
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pump();

    await tester.pageBack();
    await tester.pump();

    expect(find.text('Leave without confirmation?'), findsOneWidget);
    await tester.tap(button('Stay'));
    pending.complete(sampleTransfer(1000));
    await tester.pumpAndSettle();
    expect(find.text('Pix sent'), findsWidgets);
  });

  testWidgets('leaving before sending asks nothing', (tester) async {
    await openConfirm(tester, gateway);

    await tester.pageBack();
    await tester.pumpAndSettle();

    expect(find.text('Leave without confirmation?'), findsNothing);
    expect(find.text('Confirm Pix'), findsNothing);
  });

  testWidgets('a lost connection is treated as unconfirmed too', (tester) async {
    gateway.onTransfer = (_) async => throw ApiProblem.offline;
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();

    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    expect(find.text('The transfer is not confirmed yet. Try again; it will not be sent twice.'), findsOneWidget);
    expect(button('Try again'), findsOneWidget);
  });

  testWidgets('insufficient balance says so and the amount can be changed', (tester) async {
    gateway.onTransfer = (_) async => throw problem(422, 'insufficient-balance');
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '99999999');
    await tester.pump();

    await tester.tap(button('Send R\$ 999.999,99'));
    await tester.pumpAndSettle();

    expect(find.text('Not enough balance.'), findsOneWidget);
    expect(tester.widget<TextField>(amountField).readOnly, isFalse);
  });

  testWidgets('changing the amount clears a refusal about the previous amount', (tester) async {
    gateway.onTransfer = (_) async => throw problem(422, 'insufficient-balance');
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '99999999');
    await tester.pump();
    await tester.tap(button('Send R\$ 999.999,99'));
    await tester.pumpAndSettle();
    expect(find.text('Not enough balance.'), findsOneWidget);

    await tester.enterText(amountField, '1234');
    await tester.pump();

    expect(find.text('Not enough balance.'), findsNothing);
    expect(button('Send R\$ 12,34'), findsOneWidget);
  });

  testWidgets('locked fields look read-only, editable ones do not', (tester) async {
    gateway.onTransfer = (_) async => throw problem(503, 'ledger-unavailable');
    await openConfirm(tester, gateway);
    Color? fill(Finder field) => tester.widget<TextField>(field).decoration!.fillColor;
    expect(fill(amountField), isNot(UrdumePalette.vintem.surfaceMuted));

    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    expect(fill(amountField), UrdumePalette.vintem.surfaceMuted);
    expect(fill(descriptionField), UrdumePalette.vintem.surfaceMuted);
  });

  testWidgets('after a 503 no field keeps focus, so the locked amount is not left highlighted', (tester) async {
    gateway.onTransfer = (_) async => throw problem(503, 'ledger-unavailable');
    await openConfirm(tester, gateway);
    bool focused(Finder field) =>
        tester.widget<EditableText>(find.descendant(of: field, matching: find.byType(EditableText))).focusNode.hasFocus;

    await tester.enterText(amountField, '1000');
    await tester.pump();
    expect(focused(amountField), isTrue);
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    expect(tester.widget<TextField>(amountField).readOnly, isTrue);
    expect(focused(amountField), isFalse);
    expect(focused(descriptionField), isFalse);
  });

  testWidgets('a definite failure after a 503 unlocks the fields again', (tester) async {
    var attempt = 0;
    gateway.onTransfer = (_) async {
      attempt++;
      throw attempt == 1 ? problem(503, 'ledger-unavailable') : problem(422, 'insufficient-balance');
    };
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    await tester.tap(button('Try again'));
    await tester.pumpAndSettle();

    expect(find.text('Not enough balance.'), findsOneWidget);
    expect(tester.widget<TextField>(amountField).readOnly, isFalse);
    expect(button('Send R\$ 10,00'), findsOneWidget);
  });

  testWidgets('a ledger refusal after a 503 is final: it says so and unlocks the fields', (tester) async {
    var attempt = 0;
    gateway.onTransfer = (_) async {
      attempt++;
      throw attempt == 1 ? problem(503, 'ledger-unavailable') : transferRejected;
    };
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1000');
    await tester.pump();
    await tester.tap(button('Send R\$ 10,00'));
    await tester.pumpAndSettle();

    await tester.tap(button('Try again'));
    await tester.pumpAndSettle();

    expect(find.text('This transfer was refused and no money moved.'), findsOneWidget);
    expect(button('Try again'), findsNothing);
    expect(tester.widget<TextField>(amountField).readOnly, isFalse);
    expect(button('Send R\$ 10,00'), findsOneWidget);
  });

  testWidgets('over the limit names the limit the service sent', (tester) async {
    gateway.onTransfer = (_) async => throw problem(
      422,
      'limit-exceeded',
      detail: 'a single Pix transfer can move at most 300000 minor units',
      maxAmountMinor: 300000,
    );
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '300001');
    await tester.pump();

    await tester.tap(button('Send R\$ 3.000,01'));
    await tester.pumpAndSettle();

    expect(find.text('The limit per Pix is R\$ 3.000,00.'), findsOneWidget);
    expect(find.textContaining('minor units'), findsNothing);
  });

  for (final (name, refusal, copy) in [
    ('over the limit', limitExceeded, 'The limit per Pix is R\$ 5.000,00.'),
    ('own key', selfTransfer, 'This key is yours. Choose another account.'),
    ('reused key', idempotencyConflict, 'This Pix was already sent with other details. Go back and start a new Pix.'),
    ('invalid field', amountValidation, 'Some details are not valid. Check them and try again.'),
  ]) {
    testWidgets('$name shows app copy, not the service detail', (tester) async {
      gateway.onTransfer = (_) async => throw refusal;
      await openConfirm(tester, gateway);
      await tester.enterText(amountField, '1000');
      await tester.pump();

      await tester.tap(button('Send R\$ 10,00'));
      await tester.pumpAndSettle();

      expect(find.text(copy), findsOneWidget);
      expect(find.textContaining(refusal.detail!), findsNothing);
    });
  }

  testWidgets('success opens the receipt and Done returns home refreshed', (tester) async {
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '1234');
    await tester.pump();
    await tester.tap(button('Send R\$ 12,34'));
    await tester.pumpAndSettle();

    expect(find.text('R\$ 12,34'), findsOneWidget);
    expect(find.text('0b6f1c1e-0000-4000-8000-000000000001'), findsOneWidget);
    expect(find.text('Bruno Souza'), findsOneWidget);

    gateway.calls.clear();
    await tester.tap(button('Done'));
    await tester.pumpAndSettle();

    expect(find.text('Balance'), findsOneWidget);
    expect(gateway.calls, containsAll(['me', 'statement']));
  });

  testWidgets('a 401 while sending returns to sign in', (tester) async {
    gateway.onTransfer = (_) async => throw problem(401, 'unauthenticated');
    await openConfirm(tester, gateway);
    await tester.enterText(amountField, '100');
    await tester.pump();

    await tester.tap(button('Send R\$ 1,00'));
    await tester.pumpAndSettle();

    expect(button('Sign in'), findsOneWidget);
    expect(find.text('Your session ended. Sign in again.'), findsOneWidget);
  });
}
