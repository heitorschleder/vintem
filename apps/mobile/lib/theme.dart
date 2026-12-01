import 'package:cupertino_ui/cupertino_ui.dart' show CupertinoPageTransitionsBuilder;
import 'package:material_ui/material_ui.dart';

/// Vintém design tokens, mirrored from the merchant dashboard
/// (`apps/dashboard/app/tokens.css`). Neutral greys carry the interface; one
/// accent (deep teal) marks actions and focus. Status colours always travel
/// with a text label.
abstract final class Tokens {
  // Neutrals
  static const bg = Color(0xFFF6F7F7);
  static const surface = Color(0xFFFFFFFF);
  static const surfaceMuted = Color(0xFFF0F2F2);
  static const border = Color(0xFFD9DDDD);
  static const borderStrong = Color(0xFFB8BFBF);
  static const text = Color(0xFF1B2121);
  static const textMuted = Color(0xFF556060);
  static const textInverse = Color(0xFFFFFFFF);

  // Accent
  static const accent = Color(0xFF0D5C58);
  static const accentHover = Color(0xFF0A4A47);
  static const accentSubtle = Color(0xFFE3EFEE);
  static const focus = Color(0xFF1A7F79);

  // Status: background / foreground pairs
  static const successBg = Color(0xFFE4F2E7);
  static const successFg = Color(0xFF1D5E2C);
  static const warningBg = Color(0xFFFBF0D9);
  static const warningFg = Color(0xFF7A4B00);
  static const dangerBg = Color(0xFFFBE5E3);
  static const dangerFg = Color(0xFF8F1F17);
  static const infoBg = Color(0xFFE5EDF7);
  static const infoFg = Color(0xFF1F4A7A);
  static const neutralBg = Color(0xFFECEEEE);
  static const neutralFg = Color(0xFF3E4747);

  // Type
  static const textXs = 12.0;
  static const textSm = 13.0;
  static const textMd = 14.0;
  static const textLg = 16.0;
  static const textXl = 20.0;

  // Space (4 px scale)
  static const space1 = 4.0;
  static const space2 = 8.0;
  static const space3 = 12.0;
  static const space4 = 16.0;
  static const space5 = 20.0;
  static const space6 = 24.0;
  static const space8 = 32.0;

  // Shape
  static const radius = 4.0;
  static const borderRadius = BorderRadius.all(Radius.circular(radius));
  static const controlHeight = 40.0;

  /// Widest the content column gets on tablets and desktop browsers.
  static const contentMax = 560.0;

  /// Widest a dialog gets, so its text stays a readable measure on desktop.
  static const dialogMax = 400.0;

  /// Digits of equal width so amounts line up in columns.
  static const tabular = [FontFeature.tabularFigures()];
}

ThemeData buildTheme() {
  const scheme = ColorScheme(
    brightness: Brightness.light,
    primary: Tokens.accent,
    onPrimary: Tokens.textInverse,
    primaryContainer: Tokens.accentSubtle,
    onPrimaryContainer: Tokens.accentHover,
    secondary: Tokens.accent,
    onSecondary: Tokens.textInverse,
    secondaryContainer: Tokens.accentSubtle,
    onSecondaryContainer: Tokens.accentHover,
    error: Tokens.dangerFg,
    onError: Tokens.textInverse,
    errorContainer: Tokens.dangerBg,
    onErrorContainer: Tokens.dangerFg,
    surface: Tokens.surface,
    onSurface: Tokens.text,
    onSurfaceVariant: Tokens.textMuted,
    surfaceContainerLowest: Tokens.surface,
    surfaceContainerLow: Tokens.surface,
    surfaceContainer: Tokens.surface,
    surfaceContainerHigh: Tokens.surfaceMuted,
    surfaceContainerHighest: Tokens.surfaceMuted,
    outline: Tokens.borderStrong,
    outlineVariant: Tokens.border,
    surfaceTint: Colors.transparent,
    shadow: Colors.transparent,
  );

  const shape = RoundedRectangleBorder(borderRadius: Tokens.borderRadius);
  const buttonPadding = EdgeInsets.symmetric(horizontal: Tokens.space4);
  const buttonSize = Size(64, Tokens.controlHeight);
  const buttonText = TextStyle(fontSize: Tokens.textMd, fontWeight: FontWeight.w500);

  OutlineInputBorder inputBorder(Color color, [double width = 1]) =>
      OutlineInputBorder(borderRadius: Tokens.borderRadius, borderSide: BorderSide(color: color, width: width));

  final base = ThemeData(useMaterial3: true, colorScheme: scheme);
  return base.copyWith(
    scaffoldBackgroundColor: Tokens.bg,
    splashFactory: InkRipple.splashFactory,
    textTheme: base.textTheme
        .copyWith(
          titleLarge: const TextStyle(fontSize: Tokens.textXl, fontWeight: FontWeight.w600, height: 1.3),
          titleMedium: const TextStyle(fontSize: Tokens.textLg, fontWeight: FontWeight.w600, height: 1.4),
          titleSmall: const TextStyle(fontSize: Tokens.textMd, fontWeight: FontWeight.w600, height: 1.45),
          bodyLarge: const TextStyle(fontSize: Tokens.textLg, height: 1.45),
          bodyMedium: const TextStyle(fontSize: Tokens.textMd, height: 1.45),
          bodySmall: const TextStyle(fontSize: Tokens.textSm, height: 1.45, color: Tokens.textMuted),
          labelLarge: buttonText,
          labelMedium: const TextStyle(fontSize: Tokens.textSm, fontWeight: FontWeight.w500),
          labelSmall: const TextStyle(fontSize: Tokens.textXs, fontWeight: FontWeight.w500, letterSpacing: 0.2),
        )
        .apply(bodyColor: Tokens.text, displayColor: Tokens.text),
    appBarTheme: const AppBarTheme(
      backgroundColor: Tokens.surface,
      foregroundColor: Tokens.text,
      elevation: 0,
      scrolledUnderElevation: 0,
      centerTitle: false,
      titleSpacing: Tokens.space4,
      shape: Border(bottom: BorderSide(color: Tokens.border)),
      titleTextStyle: TextStyle(fontSize: Tokens.textLg, fontWeight: FontWeight.w600, color: Tokens.text),
    ),
    dialogTheme: const DialogThemeData(
      backgroundColor: Tokens.surface,
      elevation: 0,
      constraints: BoxConstraints(minWidth: 280, maxWidth: Tokens.dialogMax),
      shape: RoundedRectangleBorder(borderRadius: Tokens.borderRadius, side: BorderSide(color: Tokens.border)),
      titleTextStyle: TextStyle(fontSize: Tokens.textLg, fontWeight: FontWeight.w600, color: Tokens.text, height: 1.4),
      contentTextStyle: TextStyle(fontSize: Tokens.textMd, color: Tokens.text, height: 1.45),
    ),
    dividerTheme: const DividerThemeData(color: Tokens.border, space: 1, thickness: 1),
    cardTheme: const CardThemeData(
      elevation: 0,
      margin: EdgeInsets.zero,
      color: Tokens.surface,
      shape: RoundedRectangleBorder(borderRadius: Tokens.borderRadius, side: BorderSide(color: Tokens.border)),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        shape: shape,
        elevation: 0,
        minimumSize: buttonSize,
        padding: buttonPadding,
        textStyle: buttonText,
        disabledBackgroundColor: Tokens.neutralBg,
        disabledForegroundColor: Tokens.textMuted,
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        shape: shape,
        minimumSize: buttonSize,
        padding: buttonPadding,
        textStyle: buttonText,
        foregroundColor: Tokens.accent,
        side: const BorderSide(color: Tokens.borderStrong),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        shape: shape,
        minimumSize: buttonSize,
        padding: const EdgeInsets.symmetric(horizontal: Tokens.space3),
        textStyle: buttonText,
        foregroundColor: Tokens.accent,
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: Tokens.surface,
      isDense: true,
      contentPadding: const EdgeInsets.symmetric(horizontal: Tokens.space3, vertical: Tokens.space3),
      border: inputBorder(Tokens.borderStrong),
      enabledBorder: inputBorder(Tokens.borderStrong),
      focusedBorder: inputBorder(Tokens.focus, 2),
      errorBorder: inputBorder(Tokens.dangerFg),
      focusedErrorBorder: inputBorder(Tokens.dangerFg, 2),
      disabledBorder: inputBorder(Tokens.border),
      labelStyle: const TextStyle(fontSize: Tokens.textMd, color: Tokens.textMuted),
      floatingLabelStyle: const TextStyle(fontSize: Tokens.textMd, color: Tokens.text),
      helperStyle: const TextStyle(fontSize: Tokens.textXs, color: Tokens.textMuted),
      errorStyle: const TextStyle(fontSize: Tokens.textXs, color: Tokens.dangerFg),
    ),
    snackBarTheme: const SnackBarThemeData(
      behavior: SnackBarBehavior.floating,
      backgroundColor: Tokens.text,
      contentTextStyle: TextStyle(fontSize: Tokens.textMd, color: Tokens.textInverse),
      elevation: 0,
      shape: shape,
    ),
    progressIndicatorTheme: const ProgressIndicatorThemeData(color: Tokens.accent),
    pageTransitionsTheme: const PageTransitionsTheme(builders: {
      TargetPlatform.android: FadeForwardsPageTransitionsBuilder(),
      TargetPlatform.iOS: CupertinoPageTransitionsBuilder(),
      TargetPlatform.macOS: CupertinoPageTransitionsBuilder(),
    }),
  );
}
