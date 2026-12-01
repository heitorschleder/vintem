import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:intl/intl.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/screens/receipt_screen.dart';

import '../fake_gateway.dart';
import '../helpers.dart';

Future<void> pumpReceipt(WidgetTester tester, Transfer transfer) async {
  useViewport(tester, phone);
  await tester.pumpWidget(
    MaterialApp(
      theme: buildUrdumeTheme(UrdumePalette.vintem),
      home: ReceiptScreen(transfer: transfer),
    ),
  );
}

void main() {
  testWidgets('shows amount, recipient, key, description, time and id', (tester) async {
    final base = sampleTransfer(1234);
    await pumpReceipt(
      tester,
      Transfer(
        id: base.id,
        status: 'COMPLETED',
        amountMinor: 1234,
        description: 'Lunch',
        recipient: bruno,
        recipientKey: 'bruno.souza@example.com',
        createdAt: base.createdAt,
        completedAt: base.completedAt,
      ),
    );

    expect(find.text('Pix sent'), findsOneWidget);
    expect(find.text('R\$ 12,34'), findsOneWidget);
    expect(find.text('Bruno Souza'), findsOneWidget);
    expect(find.text('CPF ***.444.777-**'), findsOneWidget);
    expect(find.text('bruno.souza@example.com'), findsOneWidget);
    expect(find.text('Lunch'), findsOneWidget);
    expect(find.text(DateFormat('d MMM y, HH:mm', 'en_US').format(base.completedAt!.toLocal())), findsOneWidget);
    expect(find.text(base.id), findsOneWidget);
    expect(find.text('Description'), findsOneWidget);
    expect(find.widgetWithText(StatusChip, 'Completed'), findsOneWidget);
    expect(find.byIcon(LucideIcons.circle_check), findsWidgets);
    expect(find.bySemanticsLabel('Step 3 of 3: Receipt'), findsOneWidget);
  });

  testWidgets('omits the description row when there is none', (tester) async {
    await pumpReceipt(tester, sampleTransfer(100));
    expect(find.text('Description'), findsNothing);
  });

  testWidgets('a transfer still pending says so', (tester) async {
    final base = sampleTransfer(100);
    await pumpReceipt(
      tester,
      Transfer(
        id: base.id,
        status: 'PENDING',
        amountMinor: 100,
        description: null,
        recipient: bruno,
        recipientKey: base.recipientKey,
        createdAt: base.createdAt,
        completedAt: null,
      ),
    );
    expect(find.text('Pix processing'), findsOneWidget);
    expect(
      find.text('The ledger has not confirmed this transfer yet. It completes on its own; check your statement.'),
      findsOneWidget,
    );
    expect(find.widgetWithText(StatusChip, 'Processing'), findsOneWidget);
    expect(find.byIcon(LucideIcons.clock), findsWidgets);
    expect(find.widgetWithText(StatusChip, 'Completed'), findsNothing);
  });
}
