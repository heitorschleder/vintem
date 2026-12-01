import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';

/// Small muted heading above a group of content.
class SectionLabel extends StatelessWidget {
  const SectionLabel(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      header: true,
      child: Padding(
        padding: const EdgeInsets.only(bottom: UrdumeTokens.space2),
        child: Text(
          text,
          style: TextStyle(
            fontSize: UrdumeTokens.textSm,
            fontWeight: FontWeight.w600,
            color: UrdumePalette.of(context).textMuted,
          ),
        ),
      ),
    );
  }
}
