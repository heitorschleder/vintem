import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../account_model.dart';
import '../widgets/account_list.dart';
import '../widgets/statement_list.dart';
import 'account_shell.dart';

/// Balance, shortcuts, Pix still processing and the newest movements.
class HomeTab extends StatelessWidget {
  const HomeTab({
    super.key,
    required this.account,
    required this.onSend,
    required this.onReceive,
    required this.onOpenTab,
  });

  /// How many movements home shows before linking to the statement.
  static const recentCount = 5;

  final AccountModel account;
  final VoidCallback onSend;
  final VoidCallback onReceive;
  final ValueChanged<AccountTab> onOpenTab;

  @override
  Widget build(BuildContext context) {
    return AccountList(account: account, children: _content);
  }

  List<Widget> _content(BuildContext context) {
    final lines = account.lines;
    final pending = account.pending;
    final hasMore = lines.length > recentCount || account.nextBefore != null;
    return [
      BalanceCard(balanceMinor: account.me!.balanceMinor),
      const SizedBox(height: UrdumeTokens.space4),
      QuickActionBar(actions: [
        QuickAction(icon: LucideIcons.send, label: 'Send Pix', onPressed: onSend),
        QuickAction(icon: LucideIcons.qr_code, label: 'Receive', onPressed: onReceive),
        QuickAction(icon: LucideIcons.key_round, label: 'My keys', onPressed: () => onOpenTab(AccountTab.keys)),
        QuickAction(
          icon: LucideIcons.receipt_text,
          label: 'Statement',
          onPressed: () => onOpenTab(AccountTab.statement),
        ),
      ]),
      const SizedBox(height: UrdumeTokens.space6),
      if (pending.isNotEmpty) ...[
        const SectionLabel('Processing'),
        Panel(
          padding: EdgeInsets.zero,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(UrdumeTokens.space4, UrdumeTokens.space3, UrdumeTokens.space4, 0),
                child: Text(
                  'Not confirmed yet. The wallet keeps trying, so do not send these again.',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ),
              for (var i = 0; i < pending.length; i++) ...[
                if (i > 0) const Divider(),
                ProcessingTransferRow(transfer: pending[i]),
              ],
            ],
          ),
        ),
        const SizedBox(height: UrdumeTokens.space6),
      ],
      const SectionLabel('Recent activity'),
      if (lines.isEmpty)
        NoMovements(
          action: OutlinedButton.icon(
            onPressed: onReceive,
            icon: const UrdumeIcon(LucideIcons.qr_code),
            label: const Text('Receive Pix'),
          ),
        )
      else ...[
        ...statementGroups(lines.take(recentCount).toList()),
        if (hasMore)
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton.icon(
              onPressed: () => onOpenTab(AccountTab.statement),
              icon: const UrdumeIcon(LucideIcons.arrow_right),
              iconAlignment: IconAlignment.end,
              label: const Text('See full statement'),
            ),
          ),
      ],
    ];
  }
}
