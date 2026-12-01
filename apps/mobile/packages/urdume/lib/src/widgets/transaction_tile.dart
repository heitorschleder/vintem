import 'package:flutter_lucide/flutter_lucide.dart';
import 'package:material_ui/material_ui.dart';

import '../palette.dart';
import 'amount_row.dart';
import 'urdume_icon.dart';

/// The kinds of movement a wallet statement shows.
enum TransactionKind {
  pixIn('Pix received', LucideIcons.arrow_down_left, incoming: true),
  pixOut('Pix sent', LucideIcons.arrow_up_right, incoming: false),
  card('Card payment', LucideIcons.credit_card, incoming: false),
  refund('Refund', LucideIcons.undo_2, incoming: true),

  /// Any other ledger entry (opening deposit, fee); pass its direction as
  /// `TransactionTile.incoming`.
  other('Account entry', LucideIcons.arrow_left_right, incoming: false);

  const TransactionKind(this.label, this.icon, {required this.incoming});

  final String label;
  final IconData icon;

  /// Money in (Pix received, refund) rather than money out, unless the tile
  /// says otherwise.
  final bool incoming;
}

/// A statement line with an icon for its kind: an [AmountRow] whose sign and
/// direction come from [kind] (or [incoming]). [pending] marks money out that is not
/// confirmed yet; money in is never pending.
class TransactionTile extends StatelessWidget {
  const TransactionTile({
    super.key,
    required this.kind,
    required this.title,
    this.subtitle,
    required this.amountMinor,
    this.pending = false,
    this.trailingCaption,
    this.incoming,
  }) : assert(
         !pending ||
             incoming != true &&
                 (incoming == false || (kind != TransactionKind.pixIn && kind != TransactionKind.refund)),
         'Only money out can be pending.',
       );

  final TransactionKind kind;
  final String title;
  final String? subtitle;

  /// Unsigned amount in centavos.
  final int amountMinor;
  final bool pending;
  final String? trailingCaption;

  /// Overrides the kind's direction; needed for [TransactionKind.other].
  final bool? incoming;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final incoming = this.incoming ?? kind.incoming;
    final (bg, fg) = incoming ? (p.successBg, p.successFg) : (p.neutralBg, p.neutralFg);
    final direction = incoming
        ? AmountDirection.incoming
        : (pending ? AmountDirection.pending : AmountDirection.outgoing);
    return AmountRow(
      title: title,
      subtitle: subtitle,
      amountMinor: amountMinor,
      direction: direction,
      trailingCaption: trailingCaption,
      spokenKind: kind.label,
      leading: Container(
        width: 36,
        height: 36,
        decoration: BoxDecoration(color: bg, shape: BoxShape.circle),
        child: Center(child: UrdumeIcon(kind.icon, color: fg)),
      ),
    );
  }
}
