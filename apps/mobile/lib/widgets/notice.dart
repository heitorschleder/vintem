import 'package:material_ui/material_ui.dart';

import '../theme.dart';

enum NoticeTone { error, success, info }

/// Feedback after an action or a failed load. Errors are announced to screen
/// readers as soon as they appear.
class Notice extends StatelessWidget {
  const Notice(this.message, {super.key, this.tone = NoticeTone.error});

  final String message;
  final NoticeTone tone;

  @override
  Widget build(BuildContext context) {
    final (bg, fg) = switch (tone) {
      NoticeTone.error => (Tokens.dangerBg, Tokens.dangerFg),
      NoticeTone.success => (Tokens.successBg, Tokens.successFg),
      NoticeTone.info => (Tokens.infoBg, Tokens.infoFg),
    };
    return Semantics(
      liveRegion: true,
      container: true,
      child: Container(
        width: double.infinity,
        padding: const EdgeInsets.symmetric(horizontal: Tokens.space3, vertical: Tokens.space2),
        decoration: BoxDecoration(
          color: bg,
          borderRadius: Tokens.borderRadius,
          border: Border(left: BorderSide(color: fg, width: 3)),
        ),
        child: Text(message, style: TextStyle(fontSize: Tokens.textSm, color: fg, height: 1.45)),
      ),
    );
  }
}
