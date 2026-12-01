import 'package:material_ui/material_ui.dart';

/// The colours of one product. Neutral greys carry the interface; one accent
/// marks actions and focus. Status colours come in background/foreground pairs
/// and always travel with a text label.
///
/// Installed by `buildUrdumeTheme` as a [ThemeExtension]; widgets read it with
/// [UrdumePalette.of].
@immutable
class UrdumePalette extends ThemeExtension<UrdumePalette> {
  const UrdumePalette({
    required this.bg,
    required this.surface,
    required this.surfaceMuted,
    required this.border,
    required this.borderStrong,
    required this.text,
    required this.textMuted,
    required this.textInverse,
    required this.accent,
    required this.accentHover,
    required this.accentSubtle,
    required this.focus,
    required this.successBg,
    required this.successFg,
    required this.warningBg,
    required this.warningFg,
    required this.dangerBg,
    required this.dangerFg,
    required this.infoBg,
    required this.infoFg,
    required this.neutralBg,
    required this.neutralFg,
  });

  final Color bg;
  final Color surface;
  final Color surfaceMuted;
  final Color border;

  /// Outline of inputs and secondary buttons; at least 3:1 against [surface].
  final Color borderStrong;
  final Color text;
  final Color textMuted;
  final Color textInverse;
  final Color accent;
  final Color accentHover;
  final Color accentSubtle;
  final Color focus;
  final Color successBg;
  final Color successFg;
  final Color warningBg;
  final Color warningFg;
  final Color dangerBg;
  final Color dangerFg;
  final Color infoBg;
  final Color infoFg;
  final Color neutralBg;
  final Color neutralFg;

  /// Vintém (payments): cool greys and a deep teal accent.
  static const vintem = UrdumePalette(
    bg: Color(0xFFF6F7F7),
    surface: Color(0xFFFFFFFF),
    surfaceMuted: Color(0xFFF0F2F2),
    border: Color(0xFFD9DDDD),
    borderStrong: Color(0xFF858E8E),
    text: Color(0xFF1B2121),
    textMuted: Color(0xFF556060),
    textInverse: Color(0xFFFFFFFF),
    accent: Color(0xFF0D5C58),
    accentHover: Color(0xFF0A4A47),
    accentSubtle: Color(0xFFE3EFEE),
    focus: Color(0xFF1A7F79),
    successBg: Color(0xFFE4F2E7),
    successFg: Color(0xFF1D5E2C),
    warningBg: Color(0xFFFBF0D9),
    warningFg: Color(0xFF7A4B00),
    dangerBg: Color(0xFFFBE5E3),
    dangerFg: Color(0xFF8F1F17),
    infoBg: Color(0xFFE5EDF7),
    infoFg: Color(0xFF1F4A7A),
    neutralBg: Color(0xFFECEEEE),
    neutralFg: Color(0xFF3E4747),
  );

  /// Balaio (marketplace): warm greys and a deep ochre accent. Status colours
  /// match Vintém; only the neutrals and the accent change.
  static const balaio = UrdumePalette(
    bg: Color(0xFFF7F6F4),
    surface: Color(0xFFFFFFFF),
    surfaceMuted: Color(0xFFF1EFEC),
    border: Color(0xFFDCD8D2),
    borderStrong: Color(0xFF948C81),
    text: Color(0xFF22201D),
    textMuted: Color(0xFF5E5850),
    textInverse: Color(0xFFFFFFFF),
    accent: Color(0xFF8A4A10),
    accentHover: Color(0xFF6F3B0C),
    accentSubtle: Color(0xFFF6ECE1),
    focus: Color(0xFFA85A14),
    successBg: Color(0xFFE4F2E7),
    successFg: Color(0xFF1D5E2C),
    warningBg: Color(0xFFFBF0D9),
    warningFg: Color(0xFF7A4B00),
    dangerBg: Color(0xFFFBE5E3),
    dangerFg: Color(0xFF8F1F17),
    infoBg: Color(0xFFE5EDF7),
    infoFg: Color(0xFF1F4A7A),
    neutralBg: Color(0xFFECEBE8),
    neutralFg: Color(0xFF45413B),
  );

  /// The palette of the surrounding theme, or [vintem] when the app's theme
  /// was not built with `buildUrdumeTheme`.
  static UrdumePalette of(BuildContext context) => Theme.of(context).extension<UrdumePalette>() ?? vintem;

  @override
  UrdumePalette copyWith({
    Color? bg,
    Color? surface,
    Color? surfaceMuted,
    Color? border,
    Color? borderStrong,
    Color? text,
    Color? textMuted,
    Color? textInverse,
    Color? accent,
    Color? accentHover,
    Color? accentSubtle,
    Color? focus,
    Color? successBg,
    Color? successFg,
    Color? warningBg,
    Color? warningFg,
    Color? dangerBg,
    Color? dangerFg,
    Color? infoBg,
    Color? infoFg,
    Color? neutralBg,
    Color? neutralFg,
  }) {
    return UrdumePalette(
      bg: bg ?? this.bg,
      surface: surface ?? this.surface,
      surfaceMuted: surfaceMuted ?? this.surfaceMuted,
      border: border ?? this.border,
      borderStrong: borderStrong ?? this.borderStrong,
      text: text ?? this.text,
      textMuted: textMuted ?? this.textMuted,
      textInverse: textInverse ?? this.textInverse,
      accent: accent ?? this.accent,
      accentHover: accentHover ?? this.accentHover,
      accentSubtle: accentSubtle ?? this.accentSubtle,
      focus: focus ?? this.focus,
      successBg: successBg ?? this.successBg,
      successFg: successFg ?? this.successFg,
      warningBg: warningBg ?? this.warningBg,
      warningFg: warningFg ?? this.warningFg,
      dangerBg: dangerBg ?? this.dangerBg,
      dangerFg: dangerFg ?? this.dangerFg,
      infoBg: infoBg ?? this.infoBg,
      infoFg: infoFg ?? this.infoFg,
      neutralBg: neutralBg ?? this.neutralBg,
      neutralFg: neutralFg ?? this.neutralFg,
    );
  }

  @override
  UrdumePalette lerp(UrdumePalette? other, double t) {
    if (other == null) return this;
    Color mix(Color a, Color b) => Color.lerp(a, b, t)!;
    return UrdumePalette(
      bg: mix(bg, other.bg),
      surface: mix(surface, other.surface),
      surfaceMuted: mix(surfaceMuted, other.surfaceMuted),
      border: mix(border, other.border),
      borderStrong: mix(borderStrong, other.borderStrong),
      text: mix(text, other.text),
      textMuted: mix(textMuted, other.textMuted),
      textInverse: mix(textInverse, other.textInverse),
      accent: mix(accent, other.accent),
      accentHover: mix(accentHover, other.accentHover),
      accentSubtle: mix(accentSubtle, other.accentSubtle),
      focus: mix(focus, other.focus),
      successBg: mix(successBg, other.successBg),
      successFg: mix(successFg, other.successFg),
      warningBg: mix(warningBg, other.warningBg),
      warningFg: mix(warningFg, other.warningFg),
      dangerBg: mix(dangerBg, other.dangerBg),
      dangerFg: mix(dangerFg, other.dangerFg),
      infoBg: mix(infoBg, other.infoBg),
      infoFg: mix(infoFg, other.infoFg),
      neutralBg: mix(neutralBg, other.neutralBg),
      neutralFg: mix(neutralFg, other.neutralFg),
    );
  }

  List<Color> get _colors => [
        bg, surface, surfaceMuted, border, borderStrong, text, textMuted, textInverse, //
        accent, accentHover, accentSubtle, focus, successBg, successFg, warningBg, warningFg,
        dangerBg, dangerFg, infoBg, infoFg, neutralBg, neutralFg,
      ];

  @override
  bool operator ==(Object other) {
    if (identical(this, other)) return true;
    if (other is! UrdumePalette) return false;
    final mine = _colors;
    final theirs = other._colors;
    for (var i = 0; i < mine.length; i++) {
      if (mine[i] != theirs[i]) return false;
    }
    return true;
  }

  @override
  int get hashCode => Object.hashAll(_colors);
}
