import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:flutter/services.dart';
import 'package:qr_flutter/qr_flutter.dart';

import '../widgets/wallet_app_bar.dart';

import '../api/models.dart';
import '../api/problem.dart';
import '../session.dart';

/// How others pay the holder: share a Pix key, or a code (QR and
/// copy-and-paste text) made by the wallet, optionally with a fixed amount.
class ReceiveScreen extends StatefulWidget {
  const ReceiveScreen({super.key, required this.keys});

  final List<PixKey> keys;

  static const qrSize = 220.0;

  @override
  State<ReceiveScreen> createState() => _ReceiveScreenState();
}

class _ReceiveScreenState extends State<ReceiveScreen> {
  late final Session _session = SessionScope.of(context);
  final _amount = TextEditingController();

  bool _creating = false;
  ApiProblem? _error;
  PixCode? _code;

  /// Amount the shown code was made with; null means the payer chooses.
  int? _codeAmountMinor;

  /// The code panel, scrolled into view when a new code appears.
  final _codeKey = GlobalKey();

  @override
  void dispose() {
    _amount.dispose();
    super.dispose();
  }

  Future<void> _copy(String text, String confirmation) async {
    await Clipboard.setData(ClipboardData(text: text));
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(confirmation)));
  }

  Future<void> _create() async {
    if (_creating) return;
    final minor = parseAmount(_amount.text);
    final amount = minor > 0 ? minor : null;
    setState(() {
      _creating = true;
      _error = null;
    });
    try {
      final code = await _session.run((g) => g.createCode(amountMinor: amount));
      if (!mounted) return;
      setState(() {
        _code = code;
        _codeAmountMinor = amount;
      });
      // On a phone the code lands below the fold; bring it and its Copy
      // button into view.
      WidgetsBinding.instance.addPostFrameCallback((_) => _revealCode());
    } on ApiProblem catch (problem) {
      if (mounted && !problem.isUnauthenticated) setState(() => _error = problem);
    } finally {
      if (mounted) setState(() => _creating = false);
    }
  }

  void _revealCode() {
    final panel = _codeKey.currentContext;
    if (panel == null || !panel.mounted) return;
    Scrollable.ensureVisible(
      panel,
      alignmentPolicy: ScrollPositionAlignmentPolicy.keepVisibleAtEnd,
      duration: MediaQuery.disableAnimationsOf(panel) ? Duration.zero : const Duration(milliseconds: 200),
    );
  }

  @override
  Widget build(BuildContext context) {
    final code = _code;
    return Scaffold(
      appBar: const WalletAppBar(title: Text('Receive Pix')),
      body: ListView(
        padding: contentPadding(context),
        children: [
          const SectionLabel('Your Pix keys'),
          Panel(
            padding: EdgeInsets.zero,
            child: Column(
              children: [
                for (var i = 0; i < widget.keys.length; i++) ...[
                  if (i > 0) const Divider(),
                  _KeyRow(
                    pixKey: widget.keys[i],
                    onCopy: () => _copy(widget.keys[i].key, '${widget.keys[i].keyName} copied.'),
                  ),
                ],
              ],
            ),
          ),
          const SizedBox(height: UrdumeTokens.space6),
          const SectionLabel('Pix code'),
          TextField(
            controller: _amount,
            enabled: !_creating,
            decoration: const InputDecoration(
              labelText: 'Amount (optional)',
              prefixText: 'R\$ ',
              helperText: 'Leave empty to let the payer choose the amount',
            ),
            style: const TextStyle(fontFeatures: UrdumeTokens.tabular),
            keyboardType: TextInputType.number,
            inputFormatters: [AmountInputFormatter()],
            // A shown code no longer matches an edited amount.
            onChanged: (_) {
              if (_code != null) setState(() => _code = null);
            },
          ),
          const SizedBox(height: UrdumeTokens.space3),
          if (_error != null) ...[Notice(_error!.message), const SizedBox(height: UrdumeTokens.space3)],
          OutlinedButton(
            onPressed: _creating ? null : _create,
            child: _creating ? const BusyLabel('Creating…') : const Text('Create code'),
          ),
          if (code != null) ...[
            const SizedBox(height: UrdumeTokens.space4),
            Panel(
              key: _codeKey,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Center(
                    child: QrImageView(
                      data: code.copyPaste,
                      size: ReceiveScreen.qrSize,
                      padding: EdgeInsets.zero,
                      backgroundColor: UrdumePalette.of(context).surface,
                      semanticsLabel: 'Pix QR code',
                    ),
                  ),
                  const SizedBox(height: UrdumeTokens.space4),
                  DetailRow(
                    'Amount',
                    children: [
                      Text(
                        _codeAmountMinor == null ? 'Any amount' : formatBrl(_codeAmountMinor!),
                        style: const TextStyle(fontFeatures: UrdumeTokens.tabular),
                      ),
                    ],
                  ),
                  const Divider(),
                  DetailRow(
                    'Copy and paste',
                    children: [
                      Text(
                        code.copyPaste,
                        style: Theme.of(context).textTheme.bodySmall?.copyWith(color: UrdumePalette.of(context).text),
                      ),
                    ],
                  ),
                  const SizedBox(height: UrdumeTokens.space2),
                  Align(
                    alignment: Alignment.centerLeft,
                    child: OutlinedButton(
                      onPressed: () => _copy(code.copyPaste, 'Pix code copied.'),
                      child: const Text('Copy code', semanticsLabel: 'Copy Pix code'),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _KeyRow extends StatelessWidget {
  const _KeyRow({required this.pixKey, required this.onCopy});

  final PixKey pixKey;
  final VoidCallback onCopy;

  @override
  Widget build(BuildContext context) {
    // One semantics node per key, so a screen reader reads "Email,
    // ana.lima@…" next to its Copy button instead of all keys in one run.
    return Semantics(
      container: true,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(
          UrdumeTokens.space4,
          UrdumeTokens.space2,
          UrdumeTokens.space2,
          UrdumeTokens.space2,
        ),
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(pixKey.typeLabel, style: Theme.of(context).textTheme.bodySmall),
                  Text(pixKey.key),
                ],
              ),
            ),
            TextButton(
              onPressed: onCopy,
              child: Text('Copy', semanticsLabel: 'Copy ${pixKey.keyName}'),
            ),
          ],
        ),
      ),
    );
  }
}
