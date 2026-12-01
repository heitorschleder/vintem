import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';

/// A bordered surface block: the one surface level the kit uses. No shadow.
class Panel extends StatelessWidget {
  const Panel({super.key, required this.child, this.padding = const EdgeInsets.all(UrdumeTokens.space4)});

  final Widget child;
  final EdgeInsetsGeometry padding;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    return DecoratedBox(
      decoration: BoxDecoration(
        color: p.surface,
        border: Border.all(color: p.border),
        borderRadius: UrdumeTokens.borderRadius,
      ),
      child: Padding(padding: padding, child: child),
    );
  }
}
