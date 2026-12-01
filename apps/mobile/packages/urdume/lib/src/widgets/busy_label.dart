import 'package:material_ui/material_ui.dart';

import '../tokens.dart';

/// Button label with a small spinner, for actions in flight.
class BusyLabel extends StatelessWidget {
  const BusyLabel(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        const SizedBox.square(dimension: 14, child: CircularProgressIndicator(strokeWidth: 2)),
        const SizedBox(width: UrdumeTokens.space2),
        Text(text),
      ],
    );
  }
}
