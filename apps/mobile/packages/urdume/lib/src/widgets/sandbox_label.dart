import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';

/// Marks the environment as a sandbox. The [description] is the tooltip on
/// hover or long press and is read out with the label, so touch and screen
/// reader users get it too.
class SandboxLabel extends StatelessWidget {
  const SandboxLabel({super.key, this.description = 'Sandbox environment: no real money moves'});

  final String description;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    return Semantics(
      label: 'Sandbox. $description',
      excludeSemantics: true,
      child: Tooltip(
        message: description,
        child: DecoratedBox(
          decoration: BoxDecoration(
            color: p.warningBg,
            border: Border.all(color: p.warningFg),
            borderRadius: UrdumeTokens.borderRadius,
          ),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space2, vertical: 2),
            child: Text(
              'Sandbox',
              style: TextStyle(
                fontSize: UrdumeTokens.textXs,
                fontWeight: FontWeight.w600,
                color: p.warningFg,
                letterSpacing: 0.5,
                height: 1.4,
              ),
            ),
          ),
        ),
      ),
    );
  }
}
