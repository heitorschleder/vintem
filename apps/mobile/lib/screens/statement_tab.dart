import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../account_model.dart';
import '../widgets/account_list.dart';
import '../widgets/statement_list.dart';

/// Every movement loaded so far, grouped by day, with "Load more" for older
/// pages.
class StatementTab extends StatelessWidget {
  const StatementTab({super.key, required this.account});

  final AccountModel account;

  @override
  Widget build(BuildContext context) {
    return AccountList(
      account: account,
      children: (context) {
        final moreError = account.moreError;
        return [
          if (account.lines.isEmpty) const NoMovements() else ...statementGroups(account.lines),
          if (moreError != null) ...[
            Notice(moreError.message),
            const SizedBox(height: UrdumeTokens.space3),
          ],
          if (account.nextBefore != null)
            Align(
              alignment: Alignment.centerLeft,
              child: OutlinedButton(
                onPressed: account.loadingMore ? null : account.loadMore,
                child: account.loadingMore ? const BusyLabel('Loading…') : const Text('Load more'),
              ),
            ),
        ];
      },
    );
  }
}
