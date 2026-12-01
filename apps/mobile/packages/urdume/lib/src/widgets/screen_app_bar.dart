import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';

/// Padding that keeps content in a centred column of at most [maxWidth] on
/// wide screens and 16 px from the edges on phones. Apply it to the scroll
/// view itself so the whole window still scrolls on desktop browsers.
EdgeInsets contentPadding(BuildContext context, {double maxWidth = UrdumeTokens.contentMax}) {
  final width = MediaQuery.sizeOf(context).width;
  final side = math.max(UrdumeTokens.space4, (width - maxWidth) / 2);
  return EdgeInsets.fromLTRB(side, UrdumeTokens.space4, side, UrdumeTokens.space8);
}

/// App bar for a screen laid out with [contentPadding]: back button (when
/// there is a route to return to), title, an optional [badge] (usually
/// `SandboxLabel`) and an optional [trailing] action.
///
/// The bar spans the window, but its contents line up with the content
/// column, so on a desktop browser the title and actions sit above the
/// content instead of at the far edges of the window.
class ScreenAppBar extends StatelessWidget implements PreferredSizeWidget {
  const ScreenAppBar({super.key, required this.title, this.badge, this.trailing, this.automaticallyImplyLeading = true});

  final Widget title;
  final Widget? badge;
  final Widget? trailing;
  final bool automaticallyImplyLeading;

  @override
  Size get preferredSize => const Size.fromHeight(kToolbarHeight);

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final badge = this.badge;
    final trailing = this.trailing;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: p.surface,
        border: Border(bottom: BorderSide(color: p.border)),
      ),
      child: Center(
        child: ConstrainedBox(
          // The column plus the bar's own 16 px insets: the back arrow, title
          // and last action end up flush with the content edges.
          constraints: const BoxConstraints(maxWidth: UrdumeTokens.contentMax + 2 * UrdumeTokens.space4),
          child: AppBar(
            title: title,
            automaticallyImplyLeading: automaticallyImplyLeading,
            backgroundColor: Colors.transparent,
            shape: const Border(),
            actions: [
              if (badge != null) Center(child: badge),
              if (trailing == null)
                const SizedBox(width: UrdumeTokens.space4)
              else ...[
                const SizedBox(width: UrdumeTokens.space2),
                trailing,
                const SizedBox(width: UrdumeTokens.space2),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
