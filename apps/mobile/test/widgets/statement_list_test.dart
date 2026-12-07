import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:vintem_wallet/api/models.dart';
import 'package:vintem_wallet/widgets/statement_list.dart';

StatementLine _line(String kind, Direction direction, {String title = 'Line', String? counterparty}) => StatementLine(
      seq: 1,
      kind: kind,
      title: title,
      counterpartyName: counterparty,
      direction: direction,
      amountMinor: 1000,
      balanceAfterMinor: 0,
      createdAt: DateTime.now().toUtc(),
    );

Future<void> _pump(WidgetTester tester, List<StatementLine> lines) => tester.pumpWidget(
      MaterialApp(
        theme: buildUrdumeTheme(UrdumePalette.vintem),
        home: Scaffold(body: ListView(children: statementGroups(lines))),
      ),
    );

void main() {
  group('kindOf', () {
    test('maps the wallet kinds to tile kinds', () {
      expect(kindOf(_line('PIX_SENT', Direction.outgoing)), TransactionKind.pixOut);
      expect(kindOf(_line('PIX_RECEIVED', Direction.incoming)), TransactionKind.pixIn);
      expect(kindOf(_line('CHARGE_PAID', Direction.outgoing)), TransactionKind.pixOut);
      expect(kindOf(_line('OTHER', Direction.incoming)), TransactionKind.other);
      expect(kindOf(_line('SOMETHING_NEW', Direction.outgoing)), TransactionKind.other);
    });
  });

  testWidgets('a day group shows one transaction tile per line, the title read once', (tester) async {
    await _pump(tester, [_line('PIX_SENT', Direction.outgoing, title: 'Pix sent', counterparty: 'Bruno Souza')]);

    expect(find.byType(TransactionTile), findsOneWidget);
    expect(find.byIcon(LucideIcons.arrow_up_right), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'^Pix sent, Bruno Souza, money out, R\$ 10,00')), findsOneWidget);
  });

  testWidgets('an incoming OTHER entry is money in with the account-entry icon', (tester) async {
    await _pump(tester, [_line('OTHER', Direction.incoming, title: 'Sample opening deposit')]);

    expect(find.byIcon(LucideIcons.arrow_left_right), findsOneWidget);
    expect(find.text('+ R\$ 10,00'), findsOneWidget);
    final amount = tester.widget<Text>(find.text('+ R\$ 10,00'));
    expect(amount.style?.color, UrdumePalette.vintem.successFg);
  });
}
