import 'package:flutter/material.dart';

import '../api/models.dart';
import '../api/problem.dart';
import '../money.dart';
import '../session.dart';
import '../theme.dart';
import '../widgets/layout.dart';
import '../widgets/notice.dart';
import '../widgets/sandbox_label.dart';
import '../widgets/statement_list.dart';
import 'receive_screen.dart';
import 'send_screen.dart';

/// Balance and statement of the signed-in holder.
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  late final Session _session = SessionScope.of(context);

  Me? _me;
  List<StatementLine> _lines = [];
  int? _nextBefore;
  ApiProblem? _loadError;
  bool _loadingMore = false;
  ApiProblem? _moreError;
  bool _signingOut = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  /// Loads balance and the first statement page. With data already on screen
  /// a failure keeps it and shows the error above it.
  Future<void> _load() async {
    setState(() => _loadError = null);
    try {
      final results = await Future.wait<Object>([
        _session.run((g) => g.me()),
        _session.run((g) => g.statement()),
      ]);
      if (!mounted) return;
      final page = results[1] as StatementPage;
      setState(() {
        _me = results[0] as Me;
        _lines = page.items;
        _nextBefore = page.nextBefore;
        _moreError = null;
      });
    } on ApiProblem catch (problem) {
      if (mounted && !problem.isUnauthenticated) setState(() => _loadError = problem);
    }
  }

  Future<void> _loadMore() async {
    final before = _nextBefore;
    if (before == null || _loadingMore) return;
    setState(() {
      _loadingMore = true;
      _moreError = null;
    });
    try {
      final page = await _session.run((g) => g.statement(before: before));
      if (!mounted) return;
      setState(() {
        _lines = [..._lines, ...page.items];
        _nextBefore = page.nextBefore;
      });
    } on ApiProblem catch (problem) {
      if (mounted && !problem.isUnauthenticated) setState(() => _moreError = problem);
    } finally {
      if (mounted) setState(() => _loadingMore = false);
    }
  }

  /// Opens the send flow; whatever happened there (sent, still pending after
  /// a 503, abandoned) the balance and statement are reloaded on return.
  Future<void> _openSend() async {
    await Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => const SendScreen()));
    if (mounted && _session.isSignedIn) await _load();
  }

  void _openReceive(Me me) {
    Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => ReceiveScreen(keys: me.pixKeys)));
  }

  Future<void> _signOut() async {
    setState(() => _signingOut = true);
    await _session.signOut();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text(_session.holderName ?? '', maxLines: 1, overflow: TextOverflow.ellipsis),
        actions: [
          const Center(child: SandboxLabel()),
          const SizedBox(width: Tokens.space2),
          TextButton(onPressed: _signingOut ? null : _signOut, child: const Text('Sign out')),
          const SizedBox(width: Tokens.space2),
        ],
      ),
      body: _me == null && _loadError == null
          ? const Center(child: CircularProgressIndicator(semanticsLabel: 'Loading account'))
          : RefreshIndicator(
              onRefresh: _load,
              child: ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: contentPadding(context),
                children: _me == null ? _failedFirstLoad() : _content(_me!),
              ),
            ),
    );
  }

  List<Widget> _failedFirstLoad() => [
        Notice(_loadError!.message),
        const SizedBox(height: Tokens.space3),
        Align(
          alignment: Alignment.centerLeft,
          child: OutlinedButton(onPressed: _load, child: const Text('Try again')),
        ),
      ];

  List<Widget> _content(Me me) => [
        if (_loadError != null) ...[
          Notice(_loadError!.message),
          const SizedBox(height: Tokens.space3),
        ],
        Panel(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('Balance', style: Theme.of(context).textTheme.bodySmall),
              const SizedBox(height: Tokens.space1),
              Text(
                formatBrl(me.balanceMinor),
                style: const TextStyle(
                  fontSize: Tokens.textXl,
                  fontWeight: FontWeight.w600,
                  fontFeatures: Tokens.tabular,
                ),
              ),
              const SizedBox(height: Tokens.space4),
              Row(
                children: [
                  Expanded(child: FilledButton(onPressed: _openSend, child: const Text('Send Pix'))),
                  const SizedBox(width: Tokens.space3),
                  Expanded(child: OutlinedButton(onPressed: () => _openReceive(me), child: const Text('Receive'))),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: Tokens.space6),
        const SectionLabel('Statement'),
        if (_lines.isEmpty)
          Panel(
            child: Text(
              'No movements yet. Pix you send or receive appears here.',
              style: Theme.of(context).textTheme.bodySmall,
            ),
          )
        else
          ...statementGroups(_lines),
        if (_moreError != null) ...[
          Notice(_moreError!.message),
          const SizedBox(height: Tokens.space3),
        ],
        if (_nextBefore != null)
          Align(
            alignment: Alignment.centerLeft,
            child: OutlinedButton(
              onPressed: _loadingMore ? null : _loadMore,
              child: _loadingMore ? const BusyLabel('Loading…') : const Text('Load more'),
            ),
          ),
      ];
}
