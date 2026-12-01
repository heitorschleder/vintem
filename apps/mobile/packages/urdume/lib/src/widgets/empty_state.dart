import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';
import 'urdume_icon.dart';

/// What a list shows when it has nothing: what is missing, why, and the
/// next step. Sits inside whatever surface holds the list; it draws none.
class EmptyState extends StatelessWidget {
  const EmptyState({super.key, required this.title, required this.message, this.icon, this.action});

  final String title;
  final String message;
  final IconData? icon;
  final Widget? action;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final text = Theme.of(context).textTheme;
    final icon = this.icon;
    final action = this.action;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space4, vertical: UrdumeTokens.space6),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (icon != null) ...[
            Container(
              width: UrdumeTokens.minTap,
              height: UrdumeTokens.minTap,
              decoration: BoxDecoration(color: p.surfaceMuted, shape: BoxShape.circle),
              child: Center(child: UrdumeIcon(icon, size: UrdumeIconSize.xl, color: p.textMuted)),
            ),
            const SizedBox(height: UrdumeTokens.space3),
          ],
          Text(title, textAlign: TextAlign.center, style: text.titleSmall),
          const SizedBox(height: UrdumeTokens.space1),
          Text(message, textAlign: TextAlign.center, style: text.bodySmall),
          if (action != null) ...[const SizedBox(height: UrdumeTokens.space4), action],
        ],
      ),
    );
  }
}
