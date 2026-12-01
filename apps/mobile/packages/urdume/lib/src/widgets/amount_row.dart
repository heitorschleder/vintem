import 'package:material_ui/material_ui.dart';

import '../money.dart';
import '../palette.dart';
import '../tokens.dart';

/// Which way money moved. [pending] is money out that is not confirmed yet;
/// the row says "Processing" in words for it.
enum AmountDirection { incoming, outgoing, pending }

/// One movement in a statement: title and optional subtitle on the left,
/// signed amount and an optional caption (usually the time) on the right.
///
/// Direction is spelled out by the sign and, for screen readers, by "money
/// in", "money out" or "processing"; colour only reinforces it.
class AmountRow extends StatelessWidget {
  const AmountRow({
    super.key,
    required this.title,
    this.subtitle,
    required this.amountMinor,
    required this.direction,
    this.trailingCaption,
    this.leading,
    this.spokenKind,
  });

  final String title;
  final String? subtitle;

  /// Unsigned amount in centavos; the sign comes from [direction].
  final int amountMinor;
  final AmountDirection direction;
  final String? trailingCaption;

  /// Shown before the text, top-aligned (e.g. a transaction type icon).
  final Widget? leading;

  /// What kind of movement this is ("Pix sent"); read first by screen readers.
  final String? spokenKind;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final subtitle = this.subtitle;
    final caption = trailingCaption;
    final leading = this.leading;
    final kind = spokenKind;
    final (sign, color, spoken) = switch (direction) {
      AmountDirection.incoming => ('+', p.successFg, 'money in'),
      AmountDirection.outgoing => ('−', p.text, 'money out'),
      AmountDirection.pending => ('−', p.textMuted, 'processing, money out'),
    };
    final shownSubtitle = direction == AmountDirection.pending
        ? (subtitle == null ? 'Processing' : 'Processing · $subtitle')
        : subtitle;
    final small = Theme.of(context).textTheme.bodySmall;
    return Semantics(
      label: [?kind, title, ?subtitle, spoken, formatBrl(amountMinor), ?caption].join(', '),
      excludeSemantics: true,
      container: true,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: UrdumeTokens.space4, vertical: UrdumeTokens.space3),
        child: LayoutBuilder(
          builder: (context, constraints) {
            final rowWidth = constraints.maxWidth;
            return Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (leading != null) ...[leading, const SizedBox(width: UrdumeTokens.space3)],
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(fontSize: UrdumeTokens.textMd, fontWeight: FontWeight.w500),
                      ),
                      if (shownSubtitle != null) ...[
                        const SizedBox(height: 2),
                        Text(shownSubtitle, maxLines: 1, overflow: TextOverflow.ellipsis, style: small),
                      ],
                    ],
                  ),
                ),
                const SizedBox(width: UrdumeTokens.space3),
                Column(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    Text(
                      '$sign ${formatBrl(amountMinor)}',
                      textAlign: TextAlign.right,
                      style: TextStyle(
                        fontSize: UrdumeTokens.textMd,
                        fontWeight: FontWeight.w600,
                        color: color,
                        fontFeatures: UrdumeTokens.tabular,
                      ),
                    ),
                    if (caption != null) ...[
                      const SizedBox(height: 2),
                      // The amount keeps its full width; a long caption takes at
                      // most a third of the row and is cut.
                      ConstrainedBox(
                        constraints: BoxConstraints(maxWidth: rowWidth / 3),
                        child: Text(
                          caption,
                          textAlign: TextAlign.right,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: small?.copyWith(fontFeatures: UrdumeTokens.tabular),
                        ),
                      ),
                    ],
                  ],
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}
