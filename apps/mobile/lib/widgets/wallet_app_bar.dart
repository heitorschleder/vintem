import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

/// App bar of every signed-in screen: the kit's [ScreenAppBar] with the
/// Sandbox label always shown, since nothing in this app moves real money.
class WalletAppBar extends StatelessWidget implements PreferredSizeWidget {
  const WalletAppBar({super.key, required this.title, this.trailing, this.automaticallyImplyLeading = true});

  final Widget title;
  final Widget? trailing;
  final bool automaticallyImplyLeading;

  @override
  Size get preferredSize => const Size.fromHeight(kToolbarHeight);

  @override
  Widget build(BuildContext context) => ScreenAppBar(
    title: title,
    badge: const SandboxLabel(),
    trailing: trailing,
    automaticallyImplyLeading: automaticallyImplyLeading,
  );
}
