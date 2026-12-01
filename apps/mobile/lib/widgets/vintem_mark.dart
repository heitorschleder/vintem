import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

/// The Vintém logo mark: a coin with a V cut into it ("vintém" is an old
/// Portuguese coin). Same 24×24 drawing as the dashboard's `VintemMark`,
/// painted in the accent. Hidden from screen readers: the word "Vintém" is
/// always written next to it.
class VintemMark extends StatelessWidget {
  const VintemMark({super.key, this.size = 24});

  final double size;

  @override
  Widget build(BuildContext context) {
    return ExcludeSemantics(
      child: CustomPaint(size: Size.square(size), painter: _MarkPainter(UrdumePalette.of(context).accent)),
    );
  }
}

class _MarkPainter extends CustomPainter {
  const _MarkPainter(this.color);

  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.scale(size.width / 24);
    const center = Offset(12, 12);
    Paint stroke(double width, [int alpha = 0xFF]) => Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = width
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round
      ..color = color.withAlpha(alpha);
    canvas.drawCircle(center, 10.25, stroke(1.5));
    canvas.drawCircle(center, 7.5, stroke(1, 0x73)); // 45 % opacity
    final v = Path()
      ..moveTo(8.25, 8.25)
      ..lineTo(12, 16)
      ..lineTo(15.75, 8.25);
    canvas.drawPath(v, stroke(2));
  }

  @override
  bool shouldRepaint(_MarkPainter oldDelegate) => oldDelegate.color != color;
}

/// Mark and name together, as on sign-in and at the top of the wide layout.
class VintemBrand extends StatelessWidget {
  const VintemBrand({super.key});

  @override
  Widget build(BuildContext context) {
    return const Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        VintemMark(),
        SizedBox(width: UrdumeTokens.space2),
        Text('Vintém', style: TextStyle(fontSize: UrdumeTokens.textLg, fontWeight: FontWeight.w600)),
      ],
    );
  }
}
