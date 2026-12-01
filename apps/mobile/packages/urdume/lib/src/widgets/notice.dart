import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';

enum NoticeTone { error, success, info }

/// Feedback after an action or a failed load. Announced to screen readers as
/// soon as it appears.
class Notice extends StatelessWidget {
  const Notice(this.message, {super.key, this.tone = NoticeTone.error});

  final String message;
  final NoticeTone tone;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final (bg, fg) = switch (tone) {
      NoticeTone.error => (p.dangerBg, p.dangerFg),
      NoticeTone.success => (p.successBg, p.successFg),
      NoticeTone.info => (p.infoBg, p.infoFg),
    };
    return Semantics(
      liveRegion: true,
      container: true,
      child: Container(
        width: double.infinity,
        padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space3, vertical: UrdumeTokens.space2),
        decoration: BoxDecoration(
          color: bg,
          borderRadius: UrdumeTokens.borderRadius,
          border: Border(left: BorderSide(color: fg, width: 3)),
        ),
        child: Text(message, style: TextStyle(fontSize: UrdumeTokens.textSm, color: fg, height: 1.45)),
      ),
    );
  }
}
