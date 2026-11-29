import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

import '../api/models.dart';
import '../money.dart';
import '../theme.dart';
import '../widgets/layout.dart';
import '../widgets/notice.dart';
import '../widgets/sandbox_label.dart';

final _when = DateFormat('d MMM y, HH:mm', 'en_US');

/// What the wallet answered for a sent Pix. "Done" (or back) returns to the
/// home screen, which reloads balance and statement.
class ReceiptScreen extends StatelessWidget {
  const ReceiptScreen({super.key, required this.transfer});

  final Transfer transfer;

  void _done(BuildContext context) => Navigator.of(context).popUntil((route) => route.isFirst);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final pending = transfer.status != 'COMPLETED';
    final description = transfer.description;

    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _done(context);
      },
      child: Scaffold(
        appBar: AppBar(
          title: const Text('Receipt'),
          automaticallyImplyLeading: false,
          actions: const [Center(child: SandboxLabel()), SizedBox(width: Tokens.space4)],
        ),
        body: ListView(
          padding: contentPadding(context),
          children: [
            Semantics(
              header: true,
              child: Text(pending ? 'Pix processing' : 'Pix sent', style: theme.textTheme.titleMedium),
            ),
            const SizedBox(height: Tokens.space1),
            Text(
              formatBrl(transfer.amountMinor),
              style: const TextStyle(fontSize: Tokens.textXl, fontWeight: FontWeight.w600, fontFeatures: Tokens.tabular),
            ),
            const SizedBox(height: Tokens.space4),
            if (pending) ...[
              const Notice(
                'The ledger has not confirmed this transfer yet. It completes on its own; check your statement.',
                tone: NoticeTone.info,
              ),
              const SizedBox(height: Tokens.space4),
            ],
            Panel(
              padding: const EdgeInsets.symmetric(horizontal: Tokens.space4, vertical: Tokens.space2),
              child: Column(
                children: [
                  DetailRow('To', children: [
                    Text(transfer.recipient.name, style: theme.textTheme.titleSmall),
                    Text(
                      'CPF ${transfer.recipient.maskedDocument}',
                      style: theme.textTheme.bodySmall?.copyWith(fontFeatures: Tokens.tabular),
                    ),
                  ]),
                  const Divider(),
                  DetailRow('Key', children: [Text(transfer.recipientKey)]),
                  if (description != null && description.isNotEmpty) ...[
                    const Divider(),
                    DetailRow('Description', children: [Text(description)]),
                  ],
                  const Divider(),
                  DetailRow('Date', children: [
                    Text(
                      _when.format((transfer.completedAt ?? transfer.createdAt).toLocal()),
                      style: const TextStyle(fontFeatures: Tokens.tabular),
                    ),
                  ]),
                  const Divider(),
                  DetailRow('Transfer ID', children: [
                    Text(transfer.id, style: theme.textTheme.bodySmall?.copyWith(color: Tokens.text)),
                  ]),
                ],
              ),
            ),
            const SizedBox(height: Tokens.space4),
            FilledButton(onPressed: () => _done(context), child: const Text('Done')),
          ],
        ),
      ),
    );
  }
}
