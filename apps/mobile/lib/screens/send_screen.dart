import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../widgets/pix_steps.dart';
import '../widgets/wallet_app_bar.dart';

import '../api/problem.dart';
import '../session.dart';
import 'confirm_charge_screen.dart';
import 'confirm_transfer_screen.dart';

/// First step of a Pix: who gets it. Takes a Pix key or a copy-and-paste
/// code; a code (it always starts with `000201`) is decoded by the wallet,
/// anything else is looked up as a key. A merchant's charge code goes to
/// [ConfirmChargeScreen], everything else to [ConfirmTransferScreen].
class SendScreen extends StatefulWidget {
  const SendScreen({super.key});

  /// Payload Format Indicator `00` = `01`: every BR Code starts with it.
  static const codePrefix = '000201';

  @override
  State<SendScreen> createState() => _SendScreenState();
}

class _SendScreenState extends State<SendScreen> {
  late final Session _session = SessionScope.of(context);
  final _input = TextEditingController();

  bool _busy = false;

  /// About what was typed: empty, unknown key, malformed code.
  String? _fieldError;

  /// About the call itself: offline, ledger down.
  String? _error;

  @override
  void dispose() {
    _input.dispose();
    super.dispose();
  }

  Future<void> _continue() async {
    if (_busy) return;
    final text = _input.text.trim();
    if (text.isEmpty) {
      setState(() {
        _fieldError = 'Enter a Pix key or paste a code.';
        _error = null;
      });
      return;
    }

    setState(() {
      _busy = true;
      _fieldError = null;
      _error = null;
    });
    try {
      final Widget next;
      if (text.startsWith(SendScreen.codePrefix)) {
        final code = await _session.run((g) => g.readCode(text));
        next = code.isCharge
            ? ConfirmChargeScreen(copyPaste: text, charge: code.charge!)
            : ConfirmTransferScreen(
                recipientKey: code.key,
                recipient: code.recipient!,
                fixedAmountMinor: code.amountMinor,
              );
      } else {
        final owner = await _session.run((g) => g.lookupKey(text));
        next = ConfirmTransferScreen(recipientKey: owner.key, recipient: owner.recipient);
      }
      if (!mounted) return;
      setState(() => _busy = false);
      await Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => next));
    } on ApiProblem catch (problem) {
      if (!mounted || problem.isUnauthenticated) return;
      setState(() {
        _busy = false;
        switch (problem.slug) {
          case 'pix-key-not-found':
            _fieldError = 'No Vintém account has this key.';
          case 'charge-not-found':
            _fieldError = problem.message;
          case 'invalid-pix-code':
            _fieldError = 'This is not a valid Pix code. Copy it again and paste the whole code.';
          case 'validation':
            _fieldError = problem.message;
          default:
            _error = problem.message;
        }
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: const WalletAppBar(title: Text('Send Pix')),
      body: ListView(
        padding: contentPadding(context),
        children: [
          const PixSteps(current: 0),
          if (_error != null) ...[Notice(_error!), const SizedBox(height: UrdumeTokens.space3)],
          TextField(
            controller: _input,
            enabled: !_busy,
            autofocus: true,
            decoration: InputDecoration(
              labelText: 'Pix key or copy-and-paste code',
              prefixIcon: const UrdumeIcon(LucideIcons.key_round),
              helperText: 'Email, phone (+55…), CPF, random key, or a code that starts with 000201',
              helperMaxLines: 2,
              errorText: _fieldError,
              errorMaxLines: 3,
            ),
            keyboardType: TextInputType.text,
            autocorrect: false,
            enableSuggestions: false,
            textInputAction: TextInputAction.go,
            onSubmitted: (_) => _continue(),
          ),
          const SizedBox(height: UrdumeTokens.space4),
          _busy
            ? const FilledButton(onPressed: null, child: BusyLabel('Checking…'))
            : FilledButton.icon(
                onPressed: _continue,
                icon: const UrdumeIcon(LucideIcons.arrow_right),
                iconAlignment: IconAlignment.end,
                label: const Text('Continue'),
              ),
        ],
      ),
    );
  }
}
