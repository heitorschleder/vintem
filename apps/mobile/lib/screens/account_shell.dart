import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../account_model.dart';
import '../session.dart';
import '../widgets/vintem_mark.dart';
import '../widgets/wallet_app_bar.dart';
import 'home_tab.dart';
import 'keys_tab.dart';
import 'receive_screen.dart';
import 'send_screen.dart';
import 'statement_tab.dart';

/// The tabs of the signed-in app.
enum AccountTab {
  home('Home', LucideIcons.house),
  statement('Statement', LucideIcons.receipt_text),
  keys('Keys', LucideIcons.key_round);

  const AccountTab(this.label, this.icon);

  final String label;
  final IconData icon;
}

/// The signed-in app: holder in the app bar, three tabs (Home, Statement,
/// Keys) and the account data they share. Phones get a bottom navigation
/// bar; windows from [railBreakpoint] wide get a navigation rail with the
/// Vintém mark. Tabs stay built, so scroll position and loaded statement
/// pages survive switching.
class AccountShell extends StatefulWidget {
  const AccountShell({super.key});

  static const railBreakpoint = 840.0;

  @override
  State<AccountShell> createState() => _AccountShellState();
}

class _AccountShellState extends State<AccountShell> {
  late final Session _session = SessionScope.of(context);
  late final AccountModel _account = AccountModel(_session);
  var _tab = AccountTab.home;
  var _signingOut = false;

  @override
  void initState() {
    super.initState();
    _account.load();
  }

  @override
  void dispose() {
    _account.dispose();
    super.dispose();
  }

  void _select(AccountTab tab) => setState(() => _tab = tab);

  /// Opens the send flow; whatever happened there (sent, still pending after
  /// a 503, abandoned) the balance and statement are reloaded on return.
  Future<void> _openSend() async {
    await Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => const SendScreen()));
    if (mounted && _session.isSignedIn) await _account.load();
  }

  void _openReceive() {
    final keys = _account.me?.pixKeys ?? const [];
    Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => ReceiveScreen(keys: keys)));
  }

  Future<void> _signOut() async {
    setState(() => _signingOut = true);
    await _session.signOut();
  }

  @override
  Widget build(BuildContext context) {
    final wide = MediaQuery.sizeOf(context).width >= AccountShell.railBreakpoint;
    final name = _session.holderName ?? '';
    final scaffold = Scaffold(
      appBar: WalletAppBar(
        automaticallyImplyLeading: false,
        title: Row(
          children: [
            UrdumeAvatar(name, size: AvatarSize.sm, decorative: true),
            const SizedBox(width: UrdumeTokens.space2),
            Flexible(child: Text(name, maxLines: 1, overflow: TextOverflow.ellipsis)),
          ],
        ),
        trailing: TextButton.icon(
          onPressed: _signingOut ? null : _signOut,
          icon: const UrdumeIcon(LucideIcons.log_out),
          label: const Text('Sign out'),
        ),
      ),
      body: ListenableBuilder(
        listenable: _account,
        builder: (context, _) => IndexedStack(
          index: _tab.index,
          children: [
            HomeTab(
              key: const ValueKey('home-tab'),
              account: _account,
              onSend: _openSend,
              onReceive: _openReceive,
              onOpenTab: _select,
            ),
            StatementTab(key: const ValueKey('statement-tab'), account: _account),
            KeysTab(key: const ValueKey('keys-tab'), account: _account, onReceive: _openReceive),
          ],
        ),
      ),
      bottomNavigationBar: wide ? null : _BottomBar(selected: _tab, onSelect: _select),
    );
    if (!wide) return scaffold;
    return Scaffold(
      body: Row(
        children: [
          _Rail(selected: _tab, onSelect: _select),
          const VerticalDivider(width: 1),
          // The content column centres in the space beside the rail, not in
          // the whole window (contentPadding reads the MediaQuery width).
          Expanded(
            child: LayoutBuilder(
              builder: (context, constraints) => MediaQuery(
                data: MediaQuery.of(context).copyWith(size: constraints.biggest),
                child: scaffold,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _BottomBar extends StatelessWidget {
  const _BottomBar({required this.selected, required this.onSelect});

  final AccountTab selected;
  final ValueChanged<AccountTab> onSelect;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    return DecoratedBox(
      decoration: BoxDecoration(border: Border(top: BorderSide(color: p.border))),
      child: NavigationBar(
        selectedIndex: selected.index,
        onDestinationSelected: (i) => onSelect(AccountTab.values[i]),
        height: 64,
        backgroundColor: p.surface,
        indicatorColor: p.accentSubtle,
        animationDuration: UrdumeTokens.durationFast,
        labelBehavior: NavigationDestinationLabelBehavior.alwaysShow,
        destinations: [
          for (final tab in AccountTab.values)
            NavigationDestination(
              icon: UrdumeIcon(tab.icon, size: UrdumeIconSize.lg, color: p.textMuted),
              selectedIcon: UrdumeIcon(tab.icon, size: UrdumeIconSize.lg, color: p.accentHover),
              label: tab.label,
            ),
        ],
      ),
    );
  }
}

class _Rail extends StatelessWidget {
  const _Rail({required this.selected, required this.onSelect});

  final AccountTab selected;
  final ValueChanged<AccountTab> onSelect;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    return NavigationRail(
      selectedIndex: selected.index,
      onDestinationSelected: (i) => onSelect(AccountTab.values[i]),
      backgroundColor: p.surface,
      indicatorColor: p.accentSubtle,
      labelType: NavigationRailLabelType.all,
      minWidth: 88,
      leading: const Padding(
        padding: EdgeInsets.only(top: UrdumeTokens.space2, bottom: UrdumeTokens.space4),
        child: Column(
          children: [
            VintemMark(size: 28),
            SizedBox(height: UrdumeTokens.space1),
            Text('Vintém', style: TextStyle(fontSize: UrdumeTokens.textSm, fontWeight: FontWeight.w600)),
          ],
        ),
      ),
      selectedLabelTextStyle: TextStyle(fontSize: UrdumeTokens.textXs, fontWeight: FontWeight.w600, color: p.accentHover),
      unselectedLabelTextStyle: TextStyle(fontSize: UrdumeTokens.textXs, fontWeight: FontWeight.w500, color: p.textMuted),
      destinations: [
        for (final tab in AccountTab.values)
          NavigationRailDestination(
            icon: UrdumeIcon(tab.icon, size: UrdumeIconSize.lg, color: p.textMuted),
            selectedIcon: UrdumeIcon(tab.icon, size: UrdumeIconSize.lg, color: p.accentHover),
            label: Text(tab.label),
          ),
      ],
    );
  }
}
