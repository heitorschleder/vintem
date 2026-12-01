import 'package:material_ui/material_ui.dart';

import '../money.dart';
import '../palette.dart';
import '../tokens.dart';

/// The account balance at the top of the home screen: the one block filled
/// with the product accent and lifted with the level-1 shadow.
///
/// [balanceMinor] is in centavos; null while it loads. [trailing] sits in the
/// top-right corner (e.g. a `SandboxLabel`).
class BalanceCard extends StatelessWidget {
  const BalanceCard({super.key, required this.balanceMinor, this.label = 'Balance', this.caption, this.trailing});

  final int? balanceMinor;
  final String label;
  final String? caption;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final balance = balanceMinor;
    final caption = this.caption;
    final trailing = this.trailing;
    final small = TextStyle(fontSize: UrdumeTokens.textSm, color: p.textInverse, height: 1.45);
    final spoken = balance == null ? '$label loading' : [label, formatBrl(balance), ?caption].join(', ');
    return Container(
      padding: const EdgeInsets.all(UrdumeTokens.space5),
      decoration: BoxDecoration(color: p.accent, borderRadius: UrdumeTokens.borderRadius, boxShadow: UrdumeTokens.shadow1),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: Semantics(
                  label: spoken,
                  container: true,
                  excludeSemantics: true,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(label, style: small.copyWith(fontWeight: FontWeight.w500)),
                      const SizedBox(height: UrdumeTokens.space1),
                      SizedBox(
                        height: 36,
                        child: balance == null
                            ? Align(
                                alignment: Alignment.centerLeft,
                                child: Container(
                                  width: 120,
                                  height: 28,
                                  decoration: BoxDecoration(
                                    color: Color.alphaBlend(p.textInverse.withAlpha(0x88), p.accent),
                                    borderRadius: UrdumeTokens.borderRadius,
                                  ),
                                ),
                              )
                            : FittedBox(
                                fit: BoxFit.scaleDown,
                                alignment: Alignment.centerLeft,
                                child: Text(
                                  formatBrl(balance),
                                  maxLines: 1,
                                  style: TextStyle(
                                    fontSize: 28,
                                    fontWeight: FontWeight.w600,
                                    color: p.textInverse,
                                    height: 1.25,
                                    fontFeatures: UrdumeTokens.tabular,
                                  ),
                                ),
                              ),
                      ),
                      if (caption != null) ...[
                        const SizedBox(height: UrdumeTokens.space1),
                        Text(caption, style: small),
                      ],
                    ],
                  ),
                ),
              ),
              if (trailing != null) ...[const SizedBox(width: UrdumeTokens.space3), trailing],
            ],
          ),
        ],
      ),
    );
  }
}
