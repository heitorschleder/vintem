import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../account_model.dart';

/// The scrolling body of an account tab: a spinner until the first load, the
/// error and "Try again" if it failed, otherwise [children] under pull to
/// refresh, with a failed reload's error above them.
class AccountList extends StatelessWidget {
  const AccountList({super.key, required this.account, required this.children});

  final AccountModel account;
  final List<Widget> Function(BuildContext context) children;

  @override
  Widget build(BuildContext context) {
    final error = account.loadError;
    if (!account.loaded && error == null) {
      return const Center(child: CircularProgressIndicator(semanticsLabel: 'Loading account'));
    }
    return RefreshIndicator(
      onRefresh: account.load,
      child: ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: contentPadding(context),
        children: [
          if (error != null) ...[
            Notice(error.message),
            const SizedBox(height: UrdumeTokens.space3),
          ],
          if (!account.loaded)
            Align(
              alignment: Alignment.centerLeft,
              child: OutlinedButton.icon(
                onPressed: account.load,
                icon: const UrdumeIcon(LucideIcons.rotate_cw),
                label: const Text('Try again'),
              ),
            )
          else
            ...children(context),
        ],
      ),
    );
  }
}

/// What the statement shows before the first movement.
class NoMovements extends StatelessWidget {
  const NoMovements({super.key, this.action});

  final Widget? action;

  @override
  Widget build(BuildContext context) {
    return Panel(
      padding: EdgeInsets.zero,
      child: EmptyState(
        icon: LucideIcons.receipt_text,
        title: 'No movements yet',
        message: 'Pix you send or receive appears here.',
        action: action,
      ),
    );
  }
}
