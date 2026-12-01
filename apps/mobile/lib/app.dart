import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import 'screens/account_shell.dart';
import 'screens/sign_in_screen.dart';
import 'session.dart';

/// Root: sign-in while there is no session, home while there is one. When a
/// session ends (sign out or a 401 anywhere) every pushed screen is dropped.
class VintemApp extends StatefulWidget {
  const VintemApp({super.key, required this.session});

  final Session session;

  @override
  State<VintemApp> createState() => _VintemAppState();
}

class _VintemAppState extends State<VintemApp> {
  final _navigator = GlobalKey<NavigatorState>();

  @override
  void initState() {
    super.initState();
    widget.session.addListener(_onSessionChanged);
  }

  @override
  void dispose() {
    widget.session.removeListener(_onSessionChanged);
    super.dispose();
  }

  void _onSessionChanged() {
    if (!widget.session.isSignedIn) _navigator.currentState?.popUntil((route) => route.isFirst);
  }

  @override
  Widget build(BuildContext context) {
    return SessionScope(
      session: widget.session,
      child: MaterialApp(
        title: 'Vintém Wallet',
        debugShowCheckedModeBanner: false,
        theme: buildUrdumeTheme(UrdumePalette.vintem),
        navigatorKey: _navigator,
        home: ListenableBuilder(
          listenable: widget.session,
          builder: (context, _) =>
              widget.session.isSignedIn ? AccountShell(key: ValueKey(widget.session.token)) : const SignInScreen(),
        ),
      ),
    );
  }
}
