import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../account_model.dart';
import '../widgets/account_list.dart';
import '../widgets/pix_key_row.dart';

/// The holder and the Pix keys others can send to, each with a copy button,
/// and a way to receive with a code instead.
class KeysTab extends StatelessWidget {
  const KeysTab({super.key, required this.account, required this.onReceive});

  final AccountModel account;
  final VoidCallback onReceive;

  @override
  Widget build(BuildContext context) {
    return AccountList(
      account: account,
      children: (context) {
        final me = account.me!;
        final keys = me.pixKeys;
        final receive = OutlinedButton.icon(
          onPressed: onReceive,
          icon: const UrdumeIcon(LucideIcons.qr_code),
          label: const Text('Receive with a code'),
        );
        return [
          Row(
            children: [
              UrdumeAvatar(me.name, size: AvatarSize.lg, decorative: true),
              const SizedBox(width: UrdumeTokens.space3),
              Expanded(
                child: Text(
                  me.name,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
            ],
          ),
          const SizedBox(height: UrdumeTokens.space6),
          const SectionLabel('Your Pix keys'),
          if (keys.isEmpty)
            Panel(
              padding: EdgeInsets.zero,
              child: EmptyState(
                icon: LucideIcons.key_round,
                title: 'No Pix keys',
                message:
                    'This sample account has no Pix keys, so others cannot send to it by key. Create a code to receive.',
                action: receive,
              ),
            )
          else ...[
            Panel(
              padding: EdgeInsets.zero,
              child: Column(
                children: [
                  for (var i = 0; i < keys.length; i++) ...[
                    if (i > 0) const Divider(),
                    PixKeyRow(
                      pixKey: keys[i],
                      onCopy: () => copyWithConfirmation(context, keys[i].key, '${keys[i].keyName} copied.'),
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(height: UrdumeTokens.space4),
            Align(alignment: Alignment.centerLeft, child: receive),
          ],
        ];
      },
    );
  }
}
