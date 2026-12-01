import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:vintem_wallet/widgets/pix_steps.dart';

Future<void> _pump(WidgetTester tester, int current) => tester.pumpWidget(
      MaterialApp(theme: buildUrdumeTheme(UrdumePalette.vintem), home: Scaffold(body: PixSteps(current: current))),
    );

void main() {
  testWidgets('reads as one node naming the current step', (tester) async {
    await _pump(tester, 1);
    expect(find.bySemanticsLabel('Step 2 of 3: Amount'), findsOneWidget);
    expect(find.text('Recipient'), findsOneWidget);
    expect(find.text('Amount'), findsOneWidget);
    expect(find.text('Receipt'), findsOneWidget);
  });

  testWidgets('done steps show a check, the rest their own icon', (tester) async {
    await _pump(tester, 2);
    expect(find.byIcon(LucideIcons.check), findsNWidgets(2));
    expect(find.byIcon(LucideIcons.receipt_text), findsOneWidget);
    expect(find.byIcon(LucideIcons.user_round), findsNothing);
  });

  testWidgets('the first step has no check', (tester) async {
    await _pump(tester, 0);
    expect(find.byIcon(LucideIcons.check), findsNothing);
    expect(find.byIcon(LucideIcons.user_round), findsOneWidget);
    expect(find.bySemanticsLabel('Step 1 of 3: Recipient'), findsOneWidget);
  });

  testWidgets('fits 320 px without overflow', (tester) async {
    tester.view.physicalSize = const Size(320, 600);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await _pump(tester, 1);
    expect(tester.takeException(), isNull);
  });
}
