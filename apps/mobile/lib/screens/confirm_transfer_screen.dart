import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:uuid/uuid.dart';

import '../widgets/pix_steps.dart';
import '../widgets/wallet_app_bar.dart';

import '../api/models.dart';
import '../api/problem.dart';
import '../session.dart';
import 'receipt_screen.dart';

/// Second step of a Pix: amount, optional description, send.
///
/// One Idempotency-Key is made per screen and sent with every attempt. When
/// an attempt ends without an answer (503 from the wallet, timeout, lost
/// connection) the transfer may already be reserved, so the fields lock and
/// "Try again" repeats the identical request: the wallet then returns the
/// same transfer instead of moving money twice. Leaving while a send is in
/// flight or unconfirmed asks first: a new Pix from scratch gets a new key and
/// could send twice.
class ConfirmTransferScreen extends StatefulWidget {
  const ConfirmTransferScreen({super.key, required this.recipientKey, required this.recipient, this.fixedAmountMinor});

  final String recipientKey;
  final Recipient recipient;

  /// Amount set by a copy-and-paste code; the holder cannot change it.
  final int? fixedAmountMinor;

  static const descriptionMax = 140;
  static const unconfirmedMessage = 'The transfer is not confirmed yet. Try again; it will not be sent twice.';

  @override
  State<ConfirmTransferScreen> createState() => _ConfirmTransferScreenState();
}

class _ConfirmTransferScreenState extends State<ConfirmTransferScreen> {
  late final Session _session = SessionScope.of(context);
  final _idempotencyKey = const Uuid().v4();
  late final _amount = TextEditingController(
    text: widget.fixedAmountMinor == null ? '' : formatAmount(widget.fixedAmountMinor!),
  );
  final _description = TextEditingController();

  bool _sending = false;

  /// The last attempt got no answer; the next one must repeat it unchanged.
  bool _unconfirmed = false;
  String? _amountError;
  String? _error;

  bool get _amountFixed => widget.fixedAmountMinor != null;
  int get _amountMinor => parseAmount(_amount.text);

  @override
  void dispose() {
    _amount.dispose();
    _description.dispose();
    super.dispose();
  }

  Future<void> _send() async {
    if (_sending) return;
    final amount = _amountMinor;
    if (amount <= 0) {
      setState(() => _amountError = 'Enter an amount.');
      return;
    }

    setState(() {
      _sending = true;
      _amountError = null;
      _error = null;
    });
    try {
      final transfer = await _session.run(
        (g) => g.transfer(
          key: widget.recipientKey,
          amountMinor: amount,
          description: _description.text.trim(),
          idempotencyKey: _idempotencyKey,
        ),
      );
      if (!mounted) return;
      await Navigator.of(context)
          .pushReplacement(MaterialPageRoute<void>(builder: (_) => ReceiptScreen(transfer: transfer)));
    } on ApiProblem catch (problem) {
      if (!mounted || problem.isUnauthenticated) return;
      final unconfirmed = problem.isOffline || problem.status >= 500;
      if (unconfirmed) {
        // The fields lock until the retry; a field keeping focus would leave
        // its caret and selection on a value that can no longer change.
        FocusScope.of(context).unfocus();
      }
      setState(() {
        _sending = false;
        if (unconfirmed) {
          _unconfirmed = true;
          _error = ConfirmTransferScreen.unconfirmedMessage;
        } else {
          // A definite answer: nothing is reserved under the key any more
          // (failed transfers release it), so the fields can change again.
          _unconfirmed = false;
          _error = problem.message;
        }
      });
    }
  }

  /// A field the holder cannot change right now (amount set by the code,
  /// fields locked while a transfer awaits confirmation) gets a muted fill and
  /// border and no focus ring, so it does not look editable. The value keeps
  /// full contrast and stays selectable.
  InputDecoration _decorate(InputDecoration base, {required bool readOnly}) {
    if (!readOnly) return base;
    final border = OutlineInputBorder(
      borderRadius: UrdumeTokens.borderRadius,
      borderSide: BorderSide(color: UrdumePalette.of(context).border),
    );
    return base.copyWith(
      fillColor: UrdumePalette.of(context).surfaceMuted,
      enabledBorder: border,
      focusedBorder: border,
    );
  }

  /// Back while sending or unconfirmed: explain the risk, leave only if asked.
  Future<void> _confirmLeave() async {
    final leave = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Leave without confirmation?'),
        content: const Text(
          'This transfer may still complete. If you leave and send it again, '
          'the money can go out twice. Pix still processing are listed on the home screen.',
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
    final locked = _sending || _unconfirmed;
    final amountReadOnly = _amountFixed || locked;
    final amount = _amountMinor;
    final String label;
    if (_unconfirmed) {
      label = 'Try again';
    } else {
      label = amount > 0 ? 'Send ${formatBrl(amount)}' : 'Send';
    }

    return PopScope(
      canPop: !_sending && !_unconfirmed,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _confirmLeave();
      },
      child: Scaffold(
        appBar: const WalletAppBar(title: Text('Confirm Pix')),
        body: ListView(
          padding: contentPadding(context),
          children: [
            const PixSteps(current: 1),
            Panel(
              padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space4, vertical: UrdumeTokens.space2),
              child: Column(
                children: [
                  DetailRow(
                    'To',
                    children: [
                      Row(
                        children: [
                          UrdumeAvatar(widget.recipient.name, size: AvatarSize.sm, decorative: true),
                          const SizedBox(width: UrdumeTokens.space2),
                          Flexible(child: Text(widget.recipient.name, style: Theme.of(context).textTheme.titleSmall)),
                        ],
                      ),
                      Text(
                        'CPF ${widget.recipient.maskedDocument}',
                        style: Theme.of(context).textTheme.bodySmall?.copyWith(fontFeatures: UrdumeTokens.tabular),
                      ),
                    ],
                  ),
                  const Divider(),
                  DetailRow('Key', children: [Text(widget.recipientKey)]),
                ],
              ),
            ),
            const SizedBox(height: UrdumeTokens.space4),
            TextField(
              controller: _amount,
              readOnly: amountReadOnly,
              decoration: _decorate(
                InputDecoration(
                  labelText: 'Amount',
                  prefixText: 'R\$ ',
                  helperText: _amountFixed ? 'Set by the Pix code' : null,
                  errorText: _amountError,
                ),
                readOnly: amountReadOnly,
              ),
              style: const TextStyle(fontFeatures: UrdumeTokens.tabular),
              keyboardType: TextInputType.number,
              inputFormatters: [AmountInputFormatter()],
              // A refusal (not enough balance, over the limit) was about the
              // previous amount; it no longer applies once the amount changes.
              onChanged: (_) => setState(() {
                _amountError = null;
                _error = null;
              }),
            ),
            const SizedBox(height: UrdumeTokens.space3),
            TextField(
              controller: _description,
              readOnly: locked,
              maxLength: ConfirmTransferScreen.descriptionMax,
              decoration: _decorate(const InputDecoration(labelText: 'Description (optional)'), readOnly: locked),
              textInputAction: TextInputAction.done,
            ),
            const SizedBox(height: UrdumeTokens.space3),
            if (_error != null) ...[
              Notice(_error!, tone: _unconfirmed ? NoticeTone.info : NoticeTone.error),
              const SizedBox(height: UrdumeTokens.space3),
            ],
            FilledButton(
              onPressed: _sending ? null : _send,
              child: _sending ? const BusyLabel('Sending…') : Text(label),
            ),
          ],
        ),
      ),
    );
  }
}
