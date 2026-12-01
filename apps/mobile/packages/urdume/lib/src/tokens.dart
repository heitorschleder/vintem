import 'package:flutter/painting.dart';

/// Structure tokens shared by every palette: type scale, 4 px spacing scale,
/// shape and widths. Colours live in `UrdumePalette`, so an app changes its
/// look by picking a palette, not by editing these.
abstract final class UrdumeTokens {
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

  // Icons (Lucide glyphs; same scale as Trama's --icon-*)
  static const iconSm = 14.0;
  static const iconMd = 16.0;
  static const iconLg = 20.0;
  static const iconXl = 24.0;

  // Avatars
  static const avatarSm = 24.0;
  static const avatarMd = 32.0;
  static const avatarLg = 40.0;

  /// Radius that turns any box into a pill or a circle.
  static const radiusFull = 999.0;

  /// Smallest height or width of anything tappable.
  static const minTap = 48.0;

  /// State changes (hover, press, selection); never longer than 200 ms.
  static const durationFast = Duration(milliseconds: 150);

  /// Elevation level 1: cards that stand above the page (the balance card).
  static const shadow1 = [
    BoxShadow(color: Color(0x14000000), blurRadius: 2, offset: Offset(0, 1)),
    BoxShadow(color: Color(0x0F000000), blurRadius: 3, offset: Offset(0, 1)),
  ];

  /// Elevation level 2: menus and sheets over content.
  static const shadow2 = [
    BoxShadow(color: Color(0x1A000000), blurRadius: 12, offset: Offset(0, 4)),
    BoxShadow(color: Color(0x0F000000), blurRadius: 4, offset: Offset(0, 2)),
  ];

  /// Digits of equal width so amounts line up in columns.
  static const tabular = [FontFeature.tabularFigures()];
}
