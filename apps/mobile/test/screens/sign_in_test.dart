import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:urdume/urdume.dart';
import 'package:vintem_wallet/widgets/vintem_mark.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/api/problem.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

Finder field(String label) => find.widgetWithText(TextField, label);

Future<void> fillAndSubmit(WidgetTester tester, {String cpf = '52998224725', String password = 'vintem-sandbox'}) async {
  await tester.enterText(field('CPF'), cpf);
  await tester.enterText(field('Password'), password);
  await tester.tap(button('Sign in'));
  await tester.pump();
}

void main() {
  late FakeGateway gateway;
  setUp(() => gateway = FakeGateway());

  testWidgets('shows the Vintém mark next to the name, with icons on the fields', (tester) async {
    await pumpApp(tester, gateway, signedIn: false);

    expect(find.byType(VintemMark), findsOneWidget);
    expect(find.text('Vintém'), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp('Vintém')), findsOneWidget);
    expect(find.byIcon(LucideIcons.id_card), findsOneWidget);
    expect(find.byIcon(LucideIcons.lock), findsOneWidget);
  });

  testWidgets('shows the sandbox label and the sample accounts', (tester) async {
    await pumpApp(tester, gateway, signedIn: false);

    expect(find.text('Sandbox'), findsOneWidget);
    expect(
      find.text('Sandbox · sample accounts: Ana 529.982.247-25, Bruno 111.444.777-35, password vintem-sandbox'),
      findsOneWidget,
    );
  });

  testWidgets('signs in with the CPF digits and opens home', (tester) async {
    String? sentDocument;
    gateway.onSignIn = (document, password) async {
      sentDocument = document;
      return const SignInResult(token: 'vw_test', holderName: 'Ana Lima');
    };
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester, cpf: '529.982.247-25');
    await tester.pumpAndSettle();

    expect(sentDocument, '52998224725');
    expect(find.text('Balance'), findsOneWidget);
  });

  testWidgets('the button is disabled while signing in', (tester) async {
    final pending = Completer<SignInResult>();
    gateway.onSignIn = (_, _) => pending.future;
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester);

    expect(isEnabled(tester, button('Signing in…')), isFalse);
    await tester.tap(button('Signing in…'));
    expect(gateway.calls.where((c) => c == 'signIn'), hasLength(1));

    pending.complete(const SignInResult(token: 'vw_test', holderName: 'Ana Lima'));
    await tester.pumpAndSettle();
  });

  testWidgets('asks for 11 digits before calling the service', (tester) async {
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester, cpf: '5299');

    expect(find.text('Enter the 11 digits of your CPF.'), findsOneWidget);
    expect(gateway.calls, isEmpty);
  });

  testWidgets('asks for the password before calling the service', (tester) async {
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester, password: '');

    expect(find.text('Enter your password.'), findsOneWidget);
    expect(gateway.calls, isEmpty);
  });

  testWidgets('wrong credentials show one message for CPF and password', (tester) async {
    gateway.onSignIn = (_, _) async => throw problem(401, 'invalid-credentials');
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester);
    await tester.pumpAndSettle();

    expect(find.text('CPF or password is incorrect.'), findsOneWidget);
    expect(isEnabled(tester, button('Sign in')), isTrue);
  });

  testWidgets('a lockout tells the holder how long to wait', (tester) async {
    gateway.onSignIn = (_, _) async => throw problem(429, 'too-many-attempts', retryAfter: const Duration(seconds: 841));
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester);
    await tester.pumpAndSettle();

    expect(find.text('Too many attempts. Try again in 15 minutes.'), findsOneWidget);
  });

  testWidgets('a lockout under a minute says 1 minute', (tester) async {
    gateway.onSignIn = (_, _) async => throw problem(429, 'too-many-attempts', retryAfter: const Duration(seconds: 20));
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester);
    await tester.pumpAndSettle();

    expect(find.text('Too many attempts. Try again in 1 minute.'), findsOneWidget);
  });

  testWidgets('an unreachable service says so', (tester) async {
    gateway.onSignIn = (_, _) async => throw ApiProblem.offline;
    await pumpApp(tester, gateway, signedIn: false);

    await fillAndSubmit(tester);
    await tester.pumpAndSettle();

    expect(find.text('Can\'t reach the wallet service. Check your connection and try again.'), findsOneWidget);
  });

  testWidgets('fits a desktop browser without overflow', (tester) async {
    await pumpApp(tester, gateway, signedIn: false, size: desktop);
    expect(tester.takeException(), isNull);
    expect(tester.getSize(find.byType(TextField).first).width, lessThanOrEqualTo(560));
  });
}
