import 'package:flutter/foundation.dart';
import 'package:flutter/semantics.dart';
import 'package:material_ui/material_ui.dart';
import 'package:http/http.dart' as http;

import 'api/wallet_api.dart';
import 'app.dart';
import 'config.dart';
import 'session.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  // On the web the semantics tree is what browsers and Playwright see as
  // labelled fields and buttons; build it from the start.
  if (kIsWeb) SemanticsBinding.instance.ensureSemantics();

  late final Session session;
  final api = WalletApi(walletUrl, http.Client(), () => session.token);
  session = Session(api);
  runApp(VintemApp(session: session));
}
