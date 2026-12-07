import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../api/models.dart';
import '../widgets/pix_steps.dart';
import '../widgets/wallet_app_bar.dart';
import 'receipt_screen.dart';

final _when = DateFormat('d MMM y, HH:mm', 'en_US');

/// What the wallet answered for a paid merchant charge. "Done" (or back)
/// returns to the home screen, which reloads balance and statement.
class ChargeReceiptScreen extends StatelessWidget {
  const ChargeReceiptScreen({super.key, required this.payment});

  final ChargePayment payment;

  void _done(BuildContext context) => Navigator.of(context).popUntil((route) => route.isFirst);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final pending = payment.status != 'COMPLETED';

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
            const PixSteps(current: 2),
            ReceiptOutcome(title: pending ? 'Pix processing' : 'Pix paid', amountMinor: payment.amountMinor, pending: pending),
            const SizedBox(height: UrdumeTokens.space4),
            if (pending) ...[
              const Notice(
                'Payments has not confirmed this payment yet. It completes on its own; check your statement.',
                tone: NoticeTone.info,
              ),
              const SizedBox(height: UrdumeTokens.space4),
            ],
            Panel(
              padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space4, vertical: UrdumeTokens.space2),
              child: Column(
                children: [
                  DetailRow('To', children: [MerchantName(payment.merchantName)]),
                  const Divider(),
                  DetailRow(
                    'Date',
                    children: [
                      Text(
                        _when.format((payment.completedAt ?? payment.createdAt).toLocal()),
                        style: const TextStyle(fontFeatures: UrdumeTokens.tabular),
                      ),
                    ],
                  ),
                  const Divider(),
                  DetailRow(
                    'Payment ID',
                    children: [
                      Text(payment.id, style: theme.textTheme.bodySmall?.copyWith(color: UrdumePalette.of(context).text)),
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

/// A merchant shown as the payee: store icon in an avatar-sized circle, the
/// name, and "Merchant" so it is not read as a person.
class MerchantName extends StatelessWidget {
  const MerchantName(this.name, {super.key});

  final String name;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final theme = Theme.of(context);
    return Row(
      children: [
        Container(
          width: UrdumeTokens.avatarSm,
          height: UrdumeTokens.avatarSm,
          decoration: BoxDecoration(color: p.surfaceMuted, shape: BoxShape.circle),
          child: const Center(child: UrdumeIcon(LucideIcons.store, size: UrdumeIconSize.sm)),
        ),
        const SizedBox(width: UrdumeTokens.space2),
        Flexible(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(name, style: theme.textTheme.titleSmall),
              Text('Merchant', style: theme.textTheme.bodySmall),
            ],
          ),
        ),
      ],
    );
  }
}
