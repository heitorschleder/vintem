import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';
import 'package:flutter/services.dart';

import '../api/problem.dart';
import '../session.dart';
import '../widgets/vintem_mark.dart';

class SignInScreen extends StatefulWidget {
  const SignInScreen({super.key});

  static const sampleAccountsHint =
      'Sandbox · sample accounts: Ana 529.982.247-25, Bruno 111.444.777-35, password vintem-sandbox';

  @override
  State<SignInScreen> createState() => _SignInScreenState();
}

class _SignInScreenState extends State<SignInScreen> {
  final _cpf = TextEditingController();
  final _password = TextEditingController();
  bool _busy = false;
  String? _cpfError;
  String? _passwordError;
  String? _error;

  @override
  void dispose() {
    _cpf.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_busy) return;
    final cpf = _cpf.text;
    final password = _password.text;
    setState(() {
      _cpfError = cpf.length == 11 ? null : 'Enter the 11 digits of your CPF.';
      _passwordError = password.isEmpty ? 'Enter your password.' : null;
      _error = null;
    });
    if (_cpfError != null || _passwordError != null) return;

    setState(() => _busy = true);
    try {
      await SessionScope.of(context).signIn(cpf, password);
      // On success the app root swaps this screen for home.
    } on ApiProblem catch (problem) {
      if (mounted) setState(() => _error = _messageFor(problem));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  static String _messageFor(ApiProblem problem) {
    switch (problem.slug) {
      case 'invalid-credentials':
        return 'CPF or password is incorrect.';
      case 'too-many-attempts':
        final wait = problem.retryAfter;
        if (wait == null) return 'Too many attempts. Try again later.';
        final minutes = (wait.inSeconds / 60).ceil().clamp(1, 1 << 20);
        return 'Too many attempts. Try again in $minutes ${minutes == 1 ? 'minute' : 'minutes'}.';
      default:
        return problem.message;
    }
  }

  @override
  Widget build(BuildContext context) {
    final ended = SessionScope.of(context).endedMessage;
    final theme = Theme.of(context);
    return Scaffold(
      body: SafeArea(
        child: ListView(
          padding: contentPadding(context, maxWidth: 400).copyWith(top: UrdumeTokens.space8),
          children: [
            Panel(
              padding: const EdgeInsets.all(UrdumeTokens.space6),
              child: AutofillGroup(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const Row(children: [VintemBrand(), SizedBox(width: UrdumeTokens.space2), SandboxLabel()]),
                    const SizedBox(height: UrdumeTokens.space4),
                    Semantics(header: true, child: Text('Sign in to your account', style: theme.textTheme.titleMedium)),
                    const SizedBox(height: UrdumeTokens.space4),
                    if (ended != null && _error == null) ...[
                      Notice(ended, tone: NoticeTone.info),
                      const SizedBox(height: UrdumeTokens.space4),
                    ],
                    if (_error != null) ...[Notice(_error!), const SizedBox(height: UrdumeTokens.space4)],
                    TextField(
                      controller: _cpf,
                      enabled: !_busy,
                      decoration: InputDecoration(
                        labelText: 'CPF',
                        helperText: '11 digits',
                        errorText: _cpfError,
                        prefixIcon: const UrdumeIcon(LucideIcons.id_card),
                      ),
                      keyboardType: TextInputType.number,
                      textInputAction: TextInputAction.next,
                      autofillHints: const [AutofillHints.username],
                      inputFormatters: [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(11)],
                    ),
                    const SizedBox(height: UrdumeTokens.space3),
                    TextField(
                      controller: _password,
                      enabled: !_busy,
                      decoration: InputDecoration(
                        labelText: 'Password',
                        errorText: _passwordError,
                        prefixIcon: const UrdumeIcon(LucideIcons.lock),
                      ),
                      obscureText: true,
                      textInputAction: TextInputAction.done,
                      autofillHints: const [AutofillHints.password],
                      onSubmitted: (_) => _submit(),
                    ),
                    const SizedBox(height: UrdumeTokens.space4),
                    FilledButton(
                      onPressed: _busy ? null : _submit,
                      child: _busy ? const BusyLabel('Signing in…') : const Text('Sign in'),
                    ),
                    const SizedBox(height: UrdumeTokens.space4),
                    Text(SignInScreen.sampleAccountsHint, style: theme.textTheme.bodySmall),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
