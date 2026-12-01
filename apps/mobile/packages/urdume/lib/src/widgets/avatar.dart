import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import '../tokens.dart';

final _startsWithLetterOrDigit = RegExp(r'^[\p{L}\p{N}]', unicode: true);

/// Up to two initials for [name]: first characters of its first and last
/// words. Words that do not start with a letter or digit, such as
/// "(sample)", are skipped; no usable word gives "?". Same rule as Trama's
/// `initials`, so a person gets the same avatar on the web and the phone.
String initials(String name) {
  final words = name.trim().split(RegExp(r'\s+')).where(_startsWithLetterOrDigit.hasMatch).toList();
  if (words.isEmpty) return '?';
  String first(String word) => String.fromCharCode(word.runes.first);
  final last = words.length > 1 ? first(words.last) : '';
  return (first(words.first) + last).toUpperCase();
}

enum AvatarSize {
  sm(UrdumeTokens.avatarSm),
  md(UrdumeTokens.avatarMd),
  lg(UrdumeTokens.avatarLg);

  const AvatarSize(this.px);

  final double px;
}

/// A person's initials in a circle. Read as the person's name; pass
/// [decorative] when the name is already written next to it, so screen
/// readers do not hear it twice.
class UrdumeAvatar extends StatelessWidget {
  const UrdumeAvatar(this.name, {super.key, this.size = AvatarSize.md, this.decorative = false});

  final String name;
  final AvatarSize size;
  final bool decorative;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final circle = Container(
      width: size.px,
      height: size.px,
      alignment: Alignment.center,
      decoration: BoxDecoration(color: p.accentSubtle, shape: BoxShape.circle),
      child: Text(
        initials(name),
        maxLines: 1,
        style: TextStyle(fontSize: size.px * 0.4, fontWeight: FontWeight.w600, color: p.accentHover, height: 1),
      ),
    );
    if (decorative) return ExcludeSemantics(child: circle);
    final spoken = name.trim().isEmpty ? 'Unknown' : name.trim();
    return Semantics(label: spoken, image: true, excludeSemantics: true, child: circle);
  }
}
