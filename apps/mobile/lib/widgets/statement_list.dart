import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';

import '../api/models.dart';
import '../money.dart';
import '../theme.dart';
import 'layout.dart';

final _day = DateFormat('EEE, d MMM y', 'en_US');
final _time = DateFormat('HH:mm', 'en_US');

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
      const SizedBox(height: Tokens.space4),
    ],
  ];
}

String _dayLabel(DateTime day, DateTime today) {
  final days = today.difference(day).inDays;
  if (days == 0) return 'Today';
  if (days == 1) return 'Yesterday';
  return _day.format(day);
}

/// One movement. Direction is spelled out by the sign and, for screen
/// readers, by "money in" / "money out"; colour only reinforces it.
class StatementRow extends StatelessWidget {
  const StatementRow({super.key, required this.line});

  final StatementLine line;

  @override
  Widget build(BuildContext context) {
    final incoming = line.direction == Direction.incoming;
    final time = _time.format(line.createdAt.toLocal());
    final counterparty = line.counterpartyName;
    return _MovementRow(
      title: line.title,
      subtitle: counterparty,
      amount: '${incoming ? '+' : '−'} ${formatBrl(line.amountMinor)}',
      amountColor: incoming ? Tokens.successFg : Tokens.text,
      time: time,
      semantics: [
        line.title,
        ?counterparty,
        incoming ? 'money in' : 'money out',
        formatBrl(line.amountMinor),
        time,
      ].join(', '),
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
    final time = _time.format(transfer.createdAt.toLocal());
    final title = 'Pix to ${transfer.recipient.name}';
    return _MovementRow(
      title: title,
      subtitle: 'Processing',
      amount: '− ${formatBrl(transfer.amountMinor)}',
      amountColor: Tokens.textMuted,
      time: time,
      semantics: [title, 'processing', 'money out', formatBrl(transfer.amountMinor), time].join(', '),
    );
  }
}

class _MovementRow extends StatelessWidget {
  const _MovementRow({
    required this.title,
    required this.subtitle,
    required this.amount,
    required this.amountColor,
    required this.time,
    required this.semantics,
  });

  final String title;
  final String? subtitle;
  final String amount;
  final Color amountColor;
  final String time;
  final String semantics;

  @override
  Widget build(BuildContext context) {
    final subtitle = this.subtitle;
    return Semantics(
      label: semantics,
      excludeSemantics: true,
      container: true,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: Tokens.space4, vertical: Tokens.space3),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: Tokens.textMd, fontWeight: FontWeight.w500),
                  ),
                  if (subtitle != null) ...[
                    const SizedBox(height: 2),
                    Text(
                      subtitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(width: Tokens.space3),
            Column(
              crossAxisAlignment: CrossAxisAlignment.end,
              children: [
                Text(
                  amount,
                  textAlign: TextAlign.right,
                  style: TextStyle(
                    fontSize: Tokens.textMd,
                    fontWeight: FontWeight.w600,
                    color: amountColor,
                    fontFeatures: Tokens.tabular,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  time,
                  textAlign: TextAlign.right,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(fontFeatures: Tokens.tabular),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
