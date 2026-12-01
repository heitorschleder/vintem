import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:intl/intl.dart';

import '../widgets/wallet_app_bar.dart';

import '../api/models.dart';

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
        appBar: const WalletAppBar(title: Text('Receipt'), automaticallyImplyLeading: false),
        body: ListView(
          padding: contentPadding(context),
          children: [
            Semantics(
              header: true,
              child: Text(pending ? 'Pix processing' : 'Pix sent', style: theme.textTheme.titleMedium),
            ),
            const SizedBox(height: UrdumeTokens.space1),
            Text(
              formatBrl(transfer.amountMinor),
              style: const TextStyle(
                fontSize: UrdumeTokens.textXl,
                fontWeight: FontWeight.w600,
                fontFeatures: UrdumeTokens.tabular,
              ),
            ),
            const SizedBox(height: UrdumeTokens.space4),
            if (pending) ...[
              const Notice(
                'The ledger has not confirmed this transfer yet. It completes on its own; check your statement.',
                tone: NoticeTone.info,
              ),
              const SizedBox(height: UrdumeTokens.space4),
            ],
            Panel(
              padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space4, vertical: UrdumeTokens.space2),
              child: Column(
                children: [
                  DetailRow(
                    'To',
                    children: [
                      Text(transfer.recipient.name, style: theme.textTheme.titleSmall),
                      Text(
                        'CPF ${transfer.recipient.maskedDocument}',
                        style: theme.textTheme.bodySmall?.copyWith(fontFeatures: UrdumeTokens.tabular),
                      ),
                    ],
                  ),
                  const Divider(),
                  DetailRow('Key', children: [Text(transfer.recipientKey)]),
                  if (description != null && description.isNotEmpty) ...[
                    const Divider(),
                    DetailRow('Description', children: [Text(description)]),
                  ],
                  const Divider(),
                  DetailRow(
                    'Date',
                    children: [
                      Text(
                        _when.format((transfer.completedAt ?? transfer.createdAt).toLocal()),
                        style: const TextStyle(fontFeatures: UrdumeTokens.tabular),
                      ),
                    ],
                  ),
                  const Divider(),
                  DetailRow(
                    'Transfer ID',
                    children: [
                      Text(
                        transfer.id,
                        style: theme.textTheme.bodySmall?.copyWith(color: UrdumePalette.of(context).text),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(height: UrdumeTokens.space4),
            FilledButton(onPressed: () => _done(context), child: const Text('Done')),
          ],
        ),
      ),
    );
  }
}
