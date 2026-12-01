import 'package:flutter/foundation.dart';

import 'api/models.dart';
import 'api/problem.dart';
import 'session.dart';

/// The signed-in holder's account as the tabs show it: profile and balance,
/// the statement pages loaded so far and the Pix still processing. Owned by
/// the account shell, so switching tabs keeps what was loaded.
class AccountModel extends ChangeNotifier {
  AccountModel(this._session);

  final Session _session;
  bool _disposed = false;

  /// Bumped by every [load]. A response from an older generation (a load or
  /// a "load more" that a newer load overtook) is dropped, so a late page
  /// cannot be appended to a refreshed first page and an old balance cannot
  /// overwrite a newer one.
  int _generation = 0;

  Me? me;
  List<StatementLine> lines = const [];

  /// Pix sent but not confirmed yet (the ledger was down); shown on home so
  /// the holder does not send them again.
  List<Transfer> pending = const [];
  int? nextBefore;
  ApiProblem? loadError;
  bool loadingMore = false;
  ApiProblem? moreError;

  bool get loaded => me != null;

  /// Loads balance, the first statement page and pending transfers. With data
  /// already on screen a failure keeps it and shows the error above it. A 401
  /// ends the session (see [Session.run]); nothing is shown for it here.
  Future<void> load() async {
    final generation = ++_generation;
    loadError = null;
    loadingMore = false;
    moreError = null;
    _changed();
    try {
      final results = await Future.wait<Object>([
        _session.run((g) => g.me()),
        _session.run((g) => g.statement()),
        _session.run((g) => g.pendingTransfers()),
      ]);
      if (generation != _generation) return;
      final page = results[1] as StatementPage;
      me = results[0] as Me;
      lines = page.items;
      nextBefore = page.nextBefore;
      pending = results[2] as List<Transfer>;
      moreError = null;
    } on ApiProblem catch (problem) {
      if (generation != _generation) return;
      if (!problem.isUnauthenticated) loadError = problem;
    }
    _changed();
  }

  Future<void> loadMore() async {
    final before = nextBefore;
    if (before == null || loadingMore) return;
    final generation = _generation;
    loadingMore = true;
    moreError = null;
    _changed();
    try {
      final page = await _session.run((g) => g.statement(before: before));
      if (generation != _generation) return;
      lines = [...lines, ...page.items];
      nextBefore = page.nextBefore;
    } on ApiProblem catch (problem) {
      if (generation == _generation && !problem.isUnauthenticated) moreError = problem;
    } finally {
      if (generation == _generation) {
        loadingMore = false;
        _changed();
      }
    }
  }

  void _changed() {
    if (!_disposed) notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
