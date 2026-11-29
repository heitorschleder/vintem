import 'package:flutter/widgets.dart';

import 'api/problem.dart';
import 'api/wallet_api.dart';

/// The signed-in holder. The token lives in memory only: restarting the app
/// means signing in again (see ADR 0011).
class Session extends ChangeNotifier {
  Session(this.gateway);

  final WalletGateway gateway;

  String? _token;
  String? _holderName;
  String? _endedMessage;

  String? get token => _token;
  String? get holderName => _holderName;
  bool get isSignedIn => _token != null;

  /// Why the previous session ended, shown once on the sign-in screen.
  String? get endedMessage => _endedMessage;

  Future<void> signIn(String document, String password) async {
    final result = await gateway.signIn(document, password);
    _token = result.token;
    _holderName = result.holderName;
    _endedMessage = null;
    notifyListeners();
  }

  Future<void> signOut() async {
    try {
      await gateway.signOut();
    } on ApiProblem {
      // The token is dropped locally either way; an unrevoked token still
      // expires server-side after its TTL.
    }
    _clear(null);
  }

  void expire(String message) => _clear(message);

  /// Runs an authenticated call. A 401 means the token the call was sent with
  /// expired or was revoked, so the session ends and the app returns to
  /// sign-in, unless the holder has signed in again since the call started.
  Future<T> run<T>(Future<T> Function(WalletGateway gateway) call) async {
    final sentWith = _token;
    try {
      return await call(gateway);
    } on ApiProblem catch (problem) {
      if (problem.isUnauthenticated && _token == sentWith) expire(ApiProblem.sessionEndedMessage);
      rethrow;
    }
  }

  void _clear(String? message) {
    _token = null;
    _holderName = null;
    _endedMessage = message;
    notifyListeners();
  }
}

/// Makes the [Session] available below the app root. The app root rebuilds
/// on session changes itself, so lookups here do not subscribe.
class SessionScope extends InheritedWidget {
  const SessionScope({super.key, required this.session, required super.child});

  final Session session;

  static Session of(BuildContext context) => context.getInheritedWidgetOfExactType<SessionScope>()!.session;

  @override
  bool updateShouldNotify(SessionScope oldWidget) => session != oldWidget.session;
}
