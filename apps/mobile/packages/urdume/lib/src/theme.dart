import 'package:cupertino_ui/cupertino_ui.dart' show CupertinoPageTransitionsBuilder;
import 'package:material_ui/material_ui.dart';

import 'palette.dart';
import 'tokens.dart';

/// Material 3 theme for [palette]: flat surfaces with a 1 px border instead
/// of shadows, 4 px corners, 40 px controls and the Urdume type scale. The
/// palette is installed as a theme extension for `UrdumePalette.of`.
ThemeData buildUrdumeTheme([UrdumePalette palette = UrdumePalette.vintem]) {
  final p = palette;
  final scheme = ColorScheme(
    brightness: Brightness.light,
    primary: p.accent,
    onPrimary: p.textInverse,
    primaryContainer: p.accentSubtle,
    onPrimaryContainer: p.accentHover,
    secondary: p.accent,
    onSecondary: p.textInverse,
    secondaryContainer: p.accentSubtle,
    onSecondaryContainer: p.accentHover,
    error: p.dangerFg,
    onError: p.textInverse,
    errorContainer: p.dangerBg,
    onErrorContainer: p.dangerFg,
    surface: p.surface,
    onSurface: p.text,
    onSurfaceVariant: p.textMuted,
    surfaceContainerLowest: p.surface,
    surfaceContainerLow: p.surface,
    surfaceContainer: p.surface,
    surfaceContainerHigh: p.surfaceMuted,
    surfaceContainerHighest: p.surfaceMuted,
    outline: p.borderStrong,
    outlineVariant: p.border,
    surfaceTint: Colors.transparent,
    shadow: Colors.transparent,
  );

  const shape = RoundedRectangleBorder(borderRadius: UrdumeTokens.borderRadius);
  const buttonPadding = EdgeInsets.symmetric(horizontal: UrdumeTokens.space4);
  const buttonSize = Size(64, UrdumeTokens.controlHeight);
  const buttonText = TextStyle(fontSize: UrdumeTokens.textMd, fontWeight: FontWeight.w500);

  OutlineInputBorder inputBorder(Color color, [double width = 1]) => OutlineInputBorder(
        borderRadius: UrdumeTokens.borderRadius,
        borderSide: BorderSide(color: color, width: width),
      );

  final base = ThemeData(useMaterial3: true, colorScheme: scheme);
  return base.copyWith(
    extensions: [palette],
    scaffoldBackgroundColor: p.bg,
    splashFactory: InkRipple.splashFactory,
    textTheme: base.textTheme
        .copyWith(
          titleLarge: const TextStyle(fontSize: UrdumeTokens.textXl, fontWeight: FontWeight.w600, height: 1.3),
          titleMedium: const TextStyle(fontSize: UrdumeTokens.textLg, fontWeight: FontWeight.w600, height: 1.4),
          titleSmall: const TextStyle(fontSize: UrdumeTokens.textMd, fontWeight: FontWeight.w600, height: 1.45),
          bodyLarge: const TextStyle(fontSize: UrdumeTokens.textLg, height: 1.45),
          bodyMedium: const TextStyle(fontSize: UrdumeTokens.textMd, height: 1.45),
          labelLarge: buttonText,
          labelMedium: const TextStyle(fontSize: UrdumeTokens.textSm, fontWeight: FontWeight.w500),
          labelSmall: const TextStyle(fontSize: UrdumeTokens.textXs, fontWeight: FontWeight.w500, letterSpacing: 0.2),
        )
        .apply(bodyColor: p.text, displayColor: p.text)
        // apply() paints bodySmall with displayColor; captions stay muted.
        .copyWith(bodySmall: TextStyle(fontSize: UrdumeTokens.textSm, height: 1.45, color: p.textMuted)),
    appBarTheme: AppBarTheme(
      backgroundColor: p.surface,
      foregroundColor: p.text,
      elevation: 0,
      scrolledUnderElevation: 0,
      centerTitle: false,
      titleSpacing: UrdumeTokens.space4,
      shape: Border(bottom: BorderSide(color: p.border)),
      titleTextStyle: TextStyle(fontSize: UrdumeTokens.textLg, fontWeight: FontWeight.w600, color: p.text),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: p.surface,
      elevation: 0,
      constraints: const BoxConstraints(minWidth: 280, maxWidth: UrdumeTokens.dialogMax),
      shape: RoundedRectangleBorder(borderRadius: UrdumeTokens.borderRadius, side: BorderSide(color: p.border)),
      titleTextStyle: TextStyle(fontSize: UrdumeTokens.textLg, fontWeight: FontWeight.w600, color: p.text, height: 1.4),
      contentTextStyle: TextStyle(fontSize: UrdumeTokens.textMd, color: p.text, height: 1.45),
    ),
    dividerTheme: DividerThemeData(color: p.border, space: 1, thickness: 1),
    cardTheme: CardThemeData(
      elevation: 0,
      margin: EdgeInsets.zero,
      color: p.surface,
      shape: RoundedRectangleBorder(borderRadius: UrdumeTokens.borderRadius, side: BorderSide(color: p.border)),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        shape: shape,
        elevation: 0,
        minimumSize: buttonSize,
        padding: buttonPadding,
        textStyle: buttonText,
        disabledBackgroundColor: p.neutralBg,
        disabledForegroundColor: p.textMuted,
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        shape: shape,
        minimumSize: buttonSize,
        padding: buttonPadding,
        textStyle: buttonText,
        foregroundColor: p.accent,
        side: BorderSide(color: p.borderStrong),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        shape: shape,
        minimumSize: buttonSize,
        padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space3),
        textStyle: buttonText,
        foregroundColor: p.accent,
      ),
    ),
    segmentedButtonTheme: SegmentedButtonThemeData(
      style: SegmentedButton.styleFrom(
        shape: shape,
        minimumSize: buttonSize,
        textStyle: buttonText,
        foregroundColor: p.text,
        selectedForegroundColor: p.accentHover,
        selectedBackgroundColor: p.accentSubtle,
        side: BorderSide(color: p.borderStrong),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: p.surface,
      isDense: true,
      contentPadding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space3, vertical: UrdumeTokens.space3),
      border: inputBorder(p.borderStrong),
      enabledBorder: inputBorder(p.borderStrong),
      focusedBorder: inputBorder(p.focus, 2),
      errorBorder: inputBorder(p.dangerFg),
      focusedErrorBorder: inputBorder(p.dangerFg, 2),
      disabledBorder: inputBorder(p.border),
      labelStyle: TextStyle(fontSize: UrdumeTokens.textMd, color: p.textMuted),
      floatingLabelStyle: TextStyle(fontSize: UrdumeTokens.textMd, color: p.text),
      helperStyle: TextStyle(fontSize: UrdumeTokens.textXs, color: p.textMuted),
      errorStyle: TextStyle(fontSize: UrdumeTokens.textXs, color: p.dangerFg),
    ),
    snackBarTheme: SnackBarThemeData(
      behavior: SnackBarBehavior.floating,
      backgroundColor: p.text,
      contentTextStyle: TextStyle(fontSize: UrdumeTokens.textMd, color: p.textInverse),
      elevation: 0,
      shape: shape,
    ),
    progressIndicatorTheme: ProgressIndicatorThemeData(color: p.accent),
    pageTransitionsTheme: const PageTransitionsTheme(builders: {
      TargetPlatform.android: FadeForwardsPageTransitionsBuilder(),
      TargetPlatform.iOS: CupertinoPageTransitionsBuilder(),
      TargetPlatform.macOS: CupertinoPageTransitionsBuilder(),
    }),
  );
}
