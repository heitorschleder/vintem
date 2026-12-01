import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:urdume/urdume.dart';
import 'package:vintem_wallet/app.dart';
import 'package:vintem_wallet/session.dart';

import 'fake_gateway.dart';

/// Phone (390 px) and desktop browser (1440 px) widths the layout must fit.
const phone = Size(390, 844);
const desktop = Size(1440, 900);

void useViewport(WidgetTester tester, Size size) {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
}

/// Pumps the whole app. With [signedIn] the session starts signed in as Ana.
/// Pass `settle: false` when a call is left pending (spinners never settle).
Future<Session> pumpApp(WidgetTester tester, FakeGateway gateway, {bool signedIn = true, Size size = phone, bool settle = true}) async {
  useViewport(tester, size);
  final session = Session(gateway);
  if (signedIn) await session.signIn('52998224725', 'vintem-sandbox');
  gateway.calls.clear();
  await tester.pumpWidget(VintemApp(session: session));
  if (settle) {
    await tester.pumpAndSettle();
  } else {
    await tester.pump();
  }
  return session;
}

/// Finds a button (any Material button type) by its visible label.
Finder button(String label) => find.ancestor(of: find.text(label), matching: find.bySubtype<ButtonStyleButton>());

bool isEnabled(WidgetTester tester, Finder finder) => tester.widget<ButtonStyleButton>(finder).onPressed != null;

/// Records what the app writes to the system clipboard.
List<String> captureClipboard(WidgetTester tester) {
  final copied = <String>[];
  tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
    if (call.method == 'Clipboard.setData') copied.add((call.arguments as Map<Object?, Object?>)['text']! as String);
    return null;
  });
  addTearDown(() => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, null));
  return copied;
}

/// Finds a home quick action (Send Pix, Receive, My keys, Statement) by its label.
Finder quickAction(String label) => find.widgetWithText(QuickAction, label);
