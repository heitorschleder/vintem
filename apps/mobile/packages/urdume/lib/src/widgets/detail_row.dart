import 'package:material_ui/material_ui.dart';

import '../tokens.dart';

/// One labelled value in a summary (recipient, receipt). The label column
/// has a fixed width so values line up down the panel.
class DetailRow extends StatelessWidget {
  const DetailRow(this.label, {super.key, required this.children, this.labelWidth = 96});

  final String label;

  /// Value lines, top to bottom.
  final List<Widget> children;

  final double labelWidth;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: UrdumeTokens.space2),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(width: labelWidth, child: Text(label, style: Theme.of(context).textTheme.bodySmall)),
          const SizedBox(width: UrdumeTokens.space3),
          Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: children)),
        ],
      ),
    );
  }
}
