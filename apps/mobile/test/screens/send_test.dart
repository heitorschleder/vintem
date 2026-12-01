import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:vintem_wallet/api/models.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

Finder get keyField => find.widgetWithText(TextField, 'Pix key or copy-and-paste code');

Future<void> openSend(WidgetTester tester, FakeGateway gateway, {Size size = phone}) async {
  await pumpApp(tester, gateway, size: size);
  await tester.tap(quickAction('Send Pix'));
  await tester.pumpAndSettle();
}

Future<void> submitKey(WidgetTester tester, String text) async {
  await tester.enterText(keyField, text);
  await tester.tap(button('Continue'));
  await tester.pumpAndSettle();
}

void main() {
  late FakeGateway gateway;
  setUp(() => gateway = FakeGateway());

  testWidgets('the send screen is step 1 and the confirm screen step 2', (tester) async {
    await openSend(tester, gateway);
    expect(find.bySemanticsLabel('Step 1 of 3: Recipient'), findsOneWidget);

    await submitKey(tester, 'bruno.souza@example.com');
    expect(find.bySemanticsLabel('Step 2 of 3: Amount'), findsOneWidget);
  });

  testWidgets('a key is looked up and opens the confirm screen with the owner', (tester) async {
    await openSend(tester, gateway);

    await submitKey(tester, '  bruno.souza@example.com ');

    expect(gateway.calls, contains('lookupKey:bruno.souza@example.com'));
    expect(find.text('Confirm Pix'), findsOneWidget);
    expect(find.text('Bruno Souza'), findsOneWidget);
    expect(find.text('CPF ***.444.777-**'), findsOneWidget);
  });

  testWidgets('a pasted code is read instead of looked up', (tester) async {
    await openSend(tester, gateway);

    await submitKey(tester, '00020126580014br.gov.bcb.pix0123bruno.souza@example.com6304ABCD');

    expect(gateway.calls, contains('readCode'));
    expect(gateway.calls.where((c) => c.startsWith('lookupKey')), isEmpty);
    expect(find.text('Confirm Pix'), findsOneWidget);
  });

  testWidgets('an unknown key is reported inline', (tester) async {
    gateway.onLookupKey = (_) async => throw problem(404, 'pix-key-not-found');
    await openSend(tester, gateway);

    await submitKey(tester, 'nobody@example.com');

    expect(find.text('No Vintém account has this key.'), findsOneWidget);
    expect(find.text('Confirm Pix'), findsNothing);
  });

  testWidgets('a malformed code is reported inline', (tester) async {
    gateway.onReadCode = (_) async => throw problem(422, 'invalid-pix-code');
    await openSend(tester, gateway);

    await submitKey(tester, '000201broken');

    expect(find.text('This is not a valid Pix code. Copy it again and paste the whole code.'), findsOneWidget);
  });

  testWidgets('an empty field asks for a key', (tester) async {
    await openSend(tester, gateway);

    await submitKey(tester, '   ');

    expect(find.text('Enter a Pix key or paste a code.'), findsOneWidget);
    expect(gateway.calls.where((c) => c.startsWith('lookupKey')), isEmpty);
  });

  testWidgets('continue is disabled while checking', (tester) async {
    final pending = Completer<KeyOwner>();
    gateway.onLookupKey = (_) => pending.future;
    await openSend(tester, gateway);

    await tester.enterText(keyField, 'bruno.souza@example.com');
    await tester.tap(button('Continue'));
    await tester.pump();

    expect(isEnabled(tester, button('Checking…')), isFalse);
    pending.complete(const KeyOwner(key: 'bruno.souza@example.com', type: 'EMAIL', recipient: bruno));
    await tester.pumpAndSettle();
  });

  testWidgets('fits a desktop browser', (tester) async {
    await openSend(tester, gateway, size: desktop);
    expect(tester.takeException(), isNull);
    expect(tester.getSize(keyField).width, lessThanOrEqualTo(560));
  });
}
