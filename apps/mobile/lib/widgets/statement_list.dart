import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../api/models.dart';

final _day = DateFormat('EEE, d MMM y', 'en_US');
final _time = DateFormat('HH:mm', 'en_US');

/// The tile kind (icon and spoken name) of a statement line. The wallet sends
/// `PIX_SENT`, `PIX_RECEIVED`, `CHARGE_PAID` (a Pix to a merchant) or `OTHER`;
/// anything newer is shown as an account entry with the direction the wallet
/// gave.
TransactionKind kindOf(StatementLine line) => switch (line.kind) {
      'PIX_SENT' || 'CHARGE_PAID' => TransactionKind.pixOut,
      'PIX_RECEIVED' => TransactionKind.pixIn,
      _ => TransactionKind.other,
    };

/// Statement lines grouped by local calendar day, newest first. Returned as
/// a flat list of widgets so the caller's scroll view stays the only one.
List<Widget> statementGroups(List<StatementLine> lines, {DateTime? now}) {
  final today = DateUtils.dateOnly(now ?? DateTime.now());
  final groups = <DateTime, List<StatementLine>>{};
  for (final line in lines) {
    groups.putIfAbsent(DateUtils.dateOnly(line.createdAt.toLocal()), () => []).add(line);
  }
  return [
    for (final MapEntry(key: day, value: dayLines) in groups.entries) ...[
      SectionLabel(_dayLabel(day, today)),
      Panel(
        padding: EdgeInsets.zero,
        child: Column(
          children: [
            for (var i = 0; i < dayLines.length; i++) ...[
              if (i > 0) const Divider(),
              StatementRow(line: dayLines[i]),
            ],
          ],
        ),
      ),
      const SizedBox(height: UrdumeTokens.space4),
    ],
  ];
}

String _dayLabel(DateTime day, DateTime today) {
  final days = today.difference(day).inDays;
  if (days == 0) return 'Today';
  if (days == 1) return 'Yesterday';
  return _day.format(day);
}

/// What a screen reader hears for a movement. The kit's tile reads its kind
/// first ("Pix sent"), and the wallet's titles already name it, so the app
/// gives the row its own label to say it once.
String _spoken(String title, String? subtitle, String direction, int amountMinor, String time) =>
    [title, ?subtitle, direction, formatBrl(amountMinor), time].join(', ');

/// One movement, with an icon for its kind. Direction is spelled out by the
/// sign and, for screen readers, by "money in" / "money out"; colour and icon
/// only reinforce it.
class StatementRow extends StatelessWidget {
  const StatementRow({super.key, required this.line});

  final StatementLine line;

  @override
  Widget build(BuildContext context) {
    final incoming = line.direction == Direction.incoming;
    final time = _time.format(line.createdAt.toLocal());
    return Semantics(
      container: true,
      excludeSemantics: true,
      label: _spoken(line.title, line.counterpartyName, incoming ? 'money in' : 'money out', line.amountMinor, time),
      child: TransactionTile(
        kind: kindOf(line),
        incoming: incoming,
        title: line.title,
        subtitle: line.counterpartyName,
        amountMinor: line.amountMinor,
        trailingCaption: time,
      ),
    );
  }
}

/// A Pix the wallet has not confirmed yet. It is not in the statement until
/// the ledger posts it; "Processing" says so in words.
class ProcessingTransferRow extends StatelessWidget {
  const ProcessingTransferRow({super.key, required this.transfer});

  final Transfer transfer;

  @override
  Widget build(BuildContext context) {
    final title = 'Pix to ${transfer.recipient.name}';
    final time = _time.format(transfer.createdAt.toLocal());
    return Semantics(
      container: true,
      excludeSemantics: true,
      label: _spoken(title, null, 'processing, money out', transfer.amountMinor, time),
      child: TransactionTile(
        kind: TransactionKind.pixOut,
        pending: true,
        title: title,
        amountMinor: transfer.amountMinor,
        trailingCaption: time,
      ),
    );
  }
}
