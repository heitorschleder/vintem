import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/api/problem.dart';
import 'package:vintem_wallet/session.dart';

import 'fake_gateway.dart';

void main() {
  late FakeGateway gateway;
  late Session session;

  setUp(() {
    gateway = FakeGateway();
    session = Session(gateway);
  });

  test('signIn keeps the token and holder name in memory', () async {
    var notified = 0;
    session.addListener(() => notified++);

    await session.signIn('52998224725', 'vintem-sandbox');

    expect(session.token, 'vw_test');
    expect(session.holderName, 'Ana Lima');
    expect(session.isSignedIn, isTrue);
    expect(notified, 1);
  });

  test('signOut revokes the token and clears the session', () async {
    await session.signIn('52998224725', 'vintem-sandbox');
    await session.signOut();
    expect(gateway.calls, contains('signOut'));
    expect(session.token, isNull);
    expect(session.endedMessage, isNull);
  });

  test('signOut clears the session even when the service is unreachable', () async {
    gateway.onSignOut = () async => throw ApiProblem.offline;
    await session.signIn('52998224725', 'vintem-sandbox');
    await session.signOut();
    expect(session.isSignedIn, isFalse);
  });

  test('a 401 on an authenticated call expires the session with a message', () async {
    gateway.onMe = () async => throw problem(401, 'unauthenticated');
    await session.signIn('52998224725', 'vintem-sandbox');

    await expectLater(session.run((g) => g.me()), throwsA(isA<ApiProblem>()));

    expect(session.isSignedIn, isFalse);
    expect(session.endedMessage, 'Your session ended. Sign in again.');
  });

  test('a 401 for a call started under an earlier token keeps the newer session', () async {
    final staleCall = Completer<void>();
    gateway.onMe = () async {
      await staleCall.future;
      throw problem(401, 'unauthenticated');
    };
    await session.signIn('52998224725', 'vintem-sandbox');
    final pending = session.run((g) => g.me());

    session.expire(ApiProblem.sessionEndedMessage);
    gateway.onSignIn = (_, _) async => const SignInResult(token: 'vw_newer', holderName: 'Ana Lima');
    await session.signIn('52998224725', 'vintem-sandbox');
    staleCall.complete();

    await expectLater(pending, throwsA(isA<ApiProblem>()));
    expect(session.token, 'vw_newer');
    expect(session.endedMessage, isNull);
  });

  test('other problems pass through and keep the session', () async {
    gateway.onMe = () async => throw problem(503, 'ledger-unavailable');
    await session.signIn('52998224725', 'vintem-sandbox');

    await expectLater(session.run((g) => g.me()), throwsA(isA<ApiProblem>()));

    expect(session.isSignedIn, isTrue);
  });

  test('signing in again clears the ended message', () async {
    await session.signIn('52998224725', 'vintem-sandbox');
    session.expire('Your session ended. Sign in again.');
    await session.signIn('52998224725', 'vintem-sandbox');
    expect(session.endedMessage, isNull);
  });
}
