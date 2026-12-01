import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

import '../api/models.dart';

/// The icon for a Pix key type.
IconData pixKeyIcon(String type) => switch (type) {
      'CPF' => LucideIcons.id_card,
      'EMAIL' => LucideIcons.mail,
      'PHONE' => LucideIcons.smartphone,
      _ => LucideIcons.key_round,
    };

/// One of the holder's Pix keys with its type and a copy button. One
/// semantics node per key, so a screen reader reads "Email,
/// ana.lima@…" next to its Copy button instead of all keys in one run.
class PixKeyRow extends StatelessWidget {
  const PixKeyRow({super.key, required this.pixKey, required this.onCopy});

  final PixKey pixKey;
  final VoidCallback onCopy;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    return Semantics(
      container: true,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(UrdumeTokens.space4, UrdumeTokens.space2, UrdumeTokens.space2, UrdumeTokens.space2),
        child: Row(
          children: [
            Container(
              width: 36,
              height: 36,
              decoration: BoxDecoration(color: p.accentSubtle, shape: BoxShape.circle),
              child: Center(child: UrdumeIcon(pixKeyIcon(pixKey.type), color: p.accentHover)),
            ),
            const SizedBox(width: UrdumeTokens.space3),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(pixKey.typeLabel, style: Theme.of(context).textTheme.bodySmall),
                  Text(pixKey.key, maxLines: 2, overflow: TextOverflow.ellipsis),
                ],
              ),
            ),
            IconButton(
              onPressed: onCopy,
              tooltip: 'Copy ${pixKey.keyName}',
              constraints: const BoxConstraints(minWidth: UrdumeTokens.minTap, minHeight: UrdumeTokens.minTap),
              color: p.accent,
              icon: const UrdumeIcon(LucideIcons.copy, size: UrdumeIconSize.lg),
            ),
          ],
        ),
      ),
    );
  }
}

/// Copies [text] and confirms it in a snackbar, replacing any shown one.
Future<void> copyWithConfirmation(BuildContext context, String text, String confirmation) async {
  final messenger = ScaffoldMessenger.of(context);
  await Clipboard.setData(ClipboardData(text: text));
  messenger
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text(confirmation)));
}
