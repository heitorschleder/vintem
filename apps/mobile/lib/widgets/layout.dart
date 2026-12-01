import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../theme.dart';
import 'sandbox_label.dart';

/// Padding that keeps content in a centred column of at most [maxWidth] on
/// wide screens and 16 px from the edges on phones. Applied to the scroll
/// view itself so the whole window still scrolls on desktop browsers.
EdgeInsets contentPadding(BuildContext context, {double maxWidth = Tokens.contentMax}) {
  final width = MediaQuery.sizeOf(context).width;
  final side = math.max(Tokens.space4, (width - maxWidth) / 2);
  return EdgeInsets.fromLTRB(side, Tokens.space4, side, Tokens.space8);
}

/// App bar of every signed-in screen: back button (when there is a route to
/// return to), title, the Sandbox label and an optional [trailing] action.
/// The bar spans the window, but its contents line up with the content
/// column, so on a desktop browser the title and actions sit above the content
/// instead of at the far edges of the window.
class ScreenAppBar extends StatelessWidget implements PreferredSizeWidget {
  const ScreenAppBar({super.key, required this.title, this.trailing, this.automaticallyImplyLeading = true});

  final Widget title;
  final Widget? trailing;
  final bool automaticallyImplyLeading;

  @override
  Size get preferredSize => const Size.fromHeight(kToolbarHeight);

  @override
  Widget build(BuildContext context) {
    final trailing = this.trailing;
    return DecoratedBox(
      decoration: const BoxDecoration(
        color: Tokens.surface,
        border: Border(bottom: BorderSide(color: Tokens.border)),
      ),
      child: Center(
        child: ConstrainedBox(
          // The column plus the bar's own 16 px insets: the back arrow, title
          // and last action end up flush with the content edges.
          constraints: const BoxConstraints(maxWidth: Tokens.contentMax + 2 * Tokens.space4),
          child: AppBar(
            title: title,
            automaticallyImplyLeading: automaticallyImplyLeading,
            backgroundColor: Colors.transparent,
            shape: const Border(),
            actions: [
              const Center(child: SandboxLabel()),
              if (trailing == null)
                const SizedBox(width: Tokens.space4)
              else ...[
                const SizedBox(width: Tokens.space2),
                trailing,
                const SizedBox(width: Tokens.space2),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

/// A white, bordered block: the one surface level the app uses.
class Panel extends StatelessWidget {
  const Panel({super.key, required this.child, this.padding = const EdgeInsets.all(Tokens.space4)});

  final Widget child;
  final EdgeInsetsGeometry padding;

  @override
  Widget build(BuildContext context) {
    return DecoratedBox(
      decoration: BoxDecoration(
        color: Tokens.surface,
        border: Border.all(color: Tokens.border),
        borderRadius: Tokens.borderRadius,
      ),
      child: Padding(padding: padding, child: child),
    );
  }
}

/// Small muted heading above a group of content.
class SectionLabel extends StatelessWidget {
  const SectionLabel(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      header: true,
      child: Padding(
        padding: const EdgeInsets.only(bottom: Tokens.space2),
        child: Text(text, style: const TextStyle(fontSize: Tokens.textSm, fontWeight: FontWeight.w600, color: Tokens.textMuted)),
      ),
    );
  }
}

/// One labelled value in a summary (recipient, receipt). The label column
/// has a fixed width so values line up down the panel.
class DetailRow extends StatelessWidget {
  const DetailRow(this.label, {super.key, required this.children});

  final String label;

  /// Value lines, top to bottom.
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: Tokens.space2),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(width: 96, child: Text(label, style: Theme.of(context).textTheme.bodySmall)),
          const SizedBox(width: Tokens.space3),
          Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: children)),
        ],
      ),
    );
  }
}

/// Button label with a small spinner, for actions in flight.
class BusyLabel extends StatelessWidget {
  const BusyLabel(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        const SizedBox.square(dimension: 14, child: CircularProgressIndicator(strokeWidth: 2)),
        const SizedBox(width: Tokens.space2),
        Text(text),
      ],
    );
  }
}
