import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:uuid/uuid.dart';

import '../api/models.dart';
import '../api/problem.dart';
import '../session.dart';
import '../widgets/pix_steps.dart';
import '../widgets/wallet_app_bar.dart';
import 'charge_receipt_screen.dart';

final _expires = DateFormat('d MMM y, HH:mm', 'en_US');

/// Second step when the pasted code is a merchant's Pix charge: who gets it
/// and the amount the merchant set, then pay.
///
/// Like [ConfirmTransferScreen], one Idempotency-Key is made per screen and
/// sent with every attempt: after an attempt with no answer (503, timeout)
/// "Try again" repeats it and the wallet never pays twice. A charge that can
/// no longer be paid (expired, paid by someone else) leaves the button off.
class ConfirmChargeScreen extends StatefulWidget {
  const ConfirmChargeScreen({super.key, required this.copyPaste, required this.charge});

  final String copyPaste;
  final ChargeInfo charge;

  static const unconfirmedMessage = 'The payment is not confirmed yet. Try again; it will not be paid twice.';

  @override
  State<ConfirmChargeScreen> createState() => _ConfirmChargeScreenState();
}

class _ConfirmChargeScreenState extends State<ConfirmChargeScreen> {
  late final Session _session = SessionScope.of(context);
  final _idempotencyKey = const Uuid().v4();

  bool _paying = false;
  bool _unconfirmed = false;
  String? _error;

  /// Set when the charge cannot be paid any more; the button stays off.
  late String? _closed = switch (widget.charge.status) {
    'PENDING' => null,
    'EXPIRED' => const ApiProblem(status: 422, slug: 'charge-expired').message,
    'PAID' || 'PARTIALLY_REFUNDED' || 'REFUNDED' => const ApiProblem(status: 409, slug: 'charge-already-paid').message,
    _ => const ApiProblem(status: 409, slug: 'charge-not-payable').message,
  };

  static const _final = {'charge-expired', 'charge-already-paid', 'charge-not-payable', 'charge-not-found'};

  Future<void> _pay() async {
    if (_paying || _closed != null) return;
    setState(() {
      _paying = true;
      _error = null;
    });
    try {
      final payment = await _session.run(
        (g) => g.payCharge(copyPaste: widget.copyPaste, idempotencyKey: _idempotencyKey),
      );
      if (!mounted) return;
      await Navigator.of(context)
          .pushReplacement(MaterialPageRoute<void>(builder: (_) => ChargeReceiptScreen(payment: payment)));
    } on ApiProblem catch (problem) {
      if (!mounted || problem.isUnauthenticated) return;
      setState(() {
        _paying = false;
        if (problem.isOffline || problem.status >= 500) {
          _unconfirmed = true;
          _error = ConfirmChargeScreen.unconfirmedMessage;
        } else if (_final.contains(problem.slug)) {
          _unconfirmed = false;
          _closed = problem.message;
        } else {
          // A definite refusal (not enough balance): nothing is reserved under the key any more.
          _unconfirmed = false;
          _error = problem.message;
        }
      });
    }
  }

  Future<void> _confirmLeave() async {
    final leave = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Leave without confirmation?'),
        content: const Text(
          'This payment may still complete. Check your statement before paying this charge again.',
        ),
        actions: [
          TextButton(onPressed: () => Navigator.of(context).pop(true), child: const Text('Leave')),
          FilledButton(onPressed: () => Navigator.of(context).pop(false), child: const Text('Stay')),
        ],
      ),
    );
    if (leave == true && mounted) Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final charge = widget.charge;
    final label = _unconfirmed ? 'Try again' : 'Pay ${charge.merchantName}';

    return PopScope(
      canPop: !_paying && !_unconfirmed,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _confirmLeave();
      },
      child: Scaffold(
        appBar: const WalletAppBar(title: Text('Pay Pix charge')),
        body: ListView(
          padding: contentPadding(context),
          children: [
            const PixSteps(current: 1),
            Panel(
              padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space4, vertical: UrdumeTokens.space2),
              child: Column(
                children: [
                  DetailRow('To', children: [MerchantName(charge.merchantName)]),
                  const Divider(),
                  DetailRow(
                    'Amount',
                    children: [
                      Text(
                        formatBrl(charge.amountMinor),
                        style: theme.textTheme.titleMedium?.copyWith(fontFeatures: UrdumeTokens.tabular),
                      ),
                      Text('Set by the merchant', style: theme.textTheme.bodySmall),
                    ],
                  ),
                  const Divider(),
                  DetailRow(
                    'Expires',
                    children: [
                      Text(
                        _expires.format(charge.expiresAt.toLocal()),
                        style: const TextStyle(fontFeatures: UrdumeTokens.tabular),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(height: UrdumeTokens.space4),
            if (_closed != null) ...[
              Notice(_closed!),
              const SizedBox(height: UrdumeTokens.space3),
            ] else if (_error != null) ...[
              Notice(_error!, tone: _unconfirmed ? NoticeTone.info : NoticeTone.error),
              const SizedBox(height: UrdumeTokens.space3),
            ],
            FilledButton(
              onPressed: _paying || _closed != null ? null : _pay,
              child: _paying ? const BusyLabel('Paying…') : Text(label),
            ),
          ],
        ),
      ),
    );
  }
}
