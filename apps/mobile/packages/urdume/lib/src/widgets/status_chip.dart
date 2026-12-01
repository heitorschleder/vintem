import 'package:flutter_lucide/flutter_lucide.dart';
import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';
import 'urdume_icon.dart';

/// The five status colours of the palette.
enum StatusTone { success, warning, danger, info, neutral }

/// The icon a status shows when the caller gives none; the same set Trama's
/// `StatusBadge` uses, so a status looks the same on the web and the phone.
IconData defaultStatusIcon(StatusTone tone) => switch (tone) {
      StatusTone.success => LucideIcons.circle_check,
      StatusTone.warning => LucideIcons.triangle_exclamation_point,
      StatusTone.danger => LucideIcons.circle_x,
      StatusTone.info => LucideIcons.info,
      StatusTone.neutral => LucideIcons.circle_dashed,
    };

/// A status in a pill: icon plus label in the tone's colour pair. The label
/// carries the meaning; icon and colour reinforce it.
class StatusChip extends StatelessWidget {
  const StatusChip(this.label, {super.key, required this.tone, this.icon});

  final String label;
  final StatusTone tone;
  final IconData? icon;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final (bg, fg) = switch (tone) {
      StatusTone.success => (p.successBg, p.successFg),
      StatusTone.warning => (p.warningBg, p.warningFg),
      StatusTone.danger => (p.dangerBg, p.dangerFg),
      StatusTone.info => (p.infoBg, p.infoFg),
      StatusTone.neutral => (p.neutralBg, p.neutralFg),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space2, vertical: 2),
      decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(UrdumeTokens.radiusFull)),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          UrdumeIcon(icon ?? defaultStatusIcon(tone), size: UrdumeIconSize.sm, color: fg),
          const SizedBox(width: UrdumeTokens.space1),
          Flexible(
            child: Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(fontSize: UrdumeTokens.textXs, fontWeight: FontWeight.w500, color: fg, height: 1.5),
            ),
          ),
        ],
      ),
    );
  }
}
