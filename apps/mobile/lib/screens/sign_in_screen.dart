import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';

import '../api/problem.dart';
import '../session.dart';
import '../theme.dart';
import '../widgets/layout.dart';
import '../widgets/notice.dart';
import '../widgets/sandbox_label.dart';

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
          padding: contentPadding(context, maxWidth: 400).copyWith(top: Tokens.space8),
          children: [
            Panel(
              padding: const EdgeInsets.all(Tokens.space6),
              child: AutofillGroup(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const Row(
                      children: [
                        Text('Vintém', style: TextStyle(fontSize: Tokens.textLg, fontWeight: FontWeight.w600)),
                        SizedBox(width: Tokens.space2),
                        SandboxLabel(),
                      ],
                    ),
                    const SizedBox(height: Tokens.space4),
                    Semantics(header: true, child: Text('Sign in to your account', style: theme.textTheme.titleMedium)),
                    const SizedBox(height: Tokens.space4),
                    if (ended != null && _error == null) ...[
                      Notice(ended, tone: NoticeTone.info),
                      const SizedBox(height: Tokens.space4),
                    ],
                    if (_error != null) ...[
                      Notice(_error!),
                      const SizedBox(height: Tokens.space4),
                    ],
                    TextField(
                      controller: _cpf,
                      enabled: !_busy,
                      decoration: InputDecoration(labelText: 'CPF', helperText: '11 digits', errorText: _cpfError),
                      keyboardType: TextInputType.number,
                      textInputAction: TextInputAction.next,
                      autofillHints: const [AutofillHints.username],
                      inputFormatters: [
                        FilteringTextInputFormatter.digitsOnly,
                        LengthLimitingTextInputFormatter(11),
                      ],
                    ),
                    const SizedBox(height: Tokens.space3),
                    TextField(
                      controller: _password,
                      enabled: !_busy,
                      decoration: InputDecoration(labelText: 'Password', errorText: _passwordError),
                      obscureText: true,
                      textInputAction: TextInputAction.done,
                      autofillHints: const [AutofillHints.password],
                      onSubmitted: (_) => _submit(),
                    ),
                    const SizedBox(height: Tokens.space4),
                    FilledButton(
                      onPressed: _busy ? null : _submit,
                      child: _busy ? const BusyLabel('Signing in…') : const Text('Sign in'),
                    ),
                    const SizedBox(height: Tokens.space4),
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
