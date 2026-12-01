import 'package:material_ui/material_ui.dart';

import '../theme.dart';

/// Marks the environment: nothing in this app moves real money.
class SandboxLabel extends StatelessWidget {
  const SandboxLabel({super.key});

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: 'Sandbox environment: no real money moves',
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: Tokens.warningBg,
          border: Border.all(color: Tokens.warningFg),
          borderRadius: Tokens.borderRadius,
        ),
        child: const Padding(
          padding: EdgeInsets.symmetric(horizontal: Tokens.space2, vertical: 2),
          child: Text(
            'Sandbox',
            style: TextStyle(
              fontSize: Tokens.textXs,
              fontWeight: FontWeight.w600,
              color: Tokens.warningFg,
              letterSpacing: 0.5,
              height: 1.4,
            ),
          ),
        ),
      ),
    );
  }
}
