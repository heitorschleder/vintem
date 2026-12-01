import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';
import 'urdume_icon.dart';

/// A shortcut on the home screen: an icon in an accent tile above its label.
/// `onPressed: null` disables it, and screen readers say so.
class QuickAction extends StatefulWidget {
  const QuickAction({super.key, required this.icon, required this.label, required this.onPressed});

  final IconData icon;
  final String label;
  final VoidCallback? onPressed;

  @override
  State<QuickAction> createState() => _QuickActionState();
}

class _QuickActionState extends State<QuickAction> {
  var _focused = false;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final QuickAction(:icon, :label, :onPressed) = widget;
    final enabled = onPressed != null;
    // The InkWell provides the tap and focus semantics; the label replaces
    // what its children would say.
    return Semantics(
      button: true,
      enabled: enabled,
      label: label,
      child: InkWell(
        onTap: onPressed,
        onFocusChange: (focused) => setState(() => _focused = focused),
        borderRadius: UrdumeTokens.borderRadius,
        child: ExcludeSemantics(
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: UrdumeTokens.minTap, minWidth: UrdumeTokens.minTap),
            child: Padding(
              padding: const EdgeInsets.symmetric(vertical: UrdumeTokens.space2, horizontal: UrdumeTokens.space1),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  AnimatedContainer(
                    duration: UrdumeTokens.durationFast,
                    width: 44,
                    height: 44,
                    decoration: BoxDecoration(
                      color: enabled ? p.accentSubtle : p.neutralBg,
                      borderRadius: UrdumeTokens.borderRadius,
                      border: _focused ? Border.all(color: p.focus, width: 2) : null,
                    ),
                    child: Center(
                      child: UrdumeIcon(icon, size: UrdumeIconSize.lg, color: enabled ? p.accentHover : p.textMuted),
                    ),
                  ),
                  const SizedBox(height: UrdumeTokens.space2),
                  Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: UrdumeTokens.textSm,
                      fontWeight: FontWeight.w500,
                      color: enabled ? p.text : p.textMuted,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Quick actions side by side, sharing the row width equally.
class QuickActionBar extends StatelessWidget {
  const QuickActionBar({super.key, required this.actions});

  final List<QuickAction> actions;

  @override
  Widget build(BuildContext context) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (var i = 0; i < actions.length; i++) ...[
          if (i > 0) const SizedBox(width: UrdumeTokens.space2),
          Expanded(child: actions[i]),
        ],
      ],
    );
  }
}
