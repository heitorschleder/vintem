import 'package:material_ui/material_ui.dart';

import '../tokens.dart';

/// The icon size scale shared with Trama.
enum UrdumeIconSize {
  sm(UrdumeTokens.iconSm),
  md(UrdumeTokens.iconMd),
  lg(UrdumeTokens.iconLg),
  xl(UrdumeTokens.iconXl);

  const UrdumeIconSize(this.px);

  final double px;
}

/// A Lucide icon at a kit size. Without [label] it is decoration next to a
/// text label and hidden from screen readers; with [label] it stands alone and
/// is read as an image with that name.
class UrdumeIcon extends StatelessWidget {
  const UrdumeIcon(this.icon, {super.key, this.size = UrdumeIconSize.md, this.label, this.color});

  final IconData icon;
  final UrdumeIconSize size;
  final String? label;

  /// Defaults to the surrounding [IconTheme] colour.
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final glyph = ExcludeSemantics(child: Icon(icon, size: size.px, color: color));
    final label = this.label;
    if (label == null) return glyph;
    return Semantics(label: label, image: true, child: glyph);
  }
}
