import 'package:material_ui/material_ui.dart';
import 'package:urdume/urdume.dart';

/// Where the holder is in sending a Pix: Recipient → Amount → Receipt. Done
/// steps show a check, the current one is in the accent. Screen readers hear
/// one line, "Step 2 of 3: Amount".
class PixSteps extends StatelessWidget {
  const PixSteps({super.key, required this.current}) : assert(current >= 0 && current <= 2);

  /// Index of the step on screen: 0 Recipient, 1 Amount, 2 Receipt.
  final int current;

  static const _steps = [
    ('Recipient', LucideIcons.user_round),
    ('Amount', LucideIcons.banknote),
    ('Receipt', LucideIcons.receipt_text),
  ];

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    return Semantics(
      label: 'Step ${current + 1} of ${_steps.length}: ${_steps[current].$1}',
      container: true,
      excludeSemantics: true,
      child: Padding(
        padding: const EdgeInsets.only(bottom: UrdumeTokens.space4),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            for (var i = 0; i < _steps.length; i++) ...[
              if (i > 0)
                Expanded(
                  child: Padding(
                    // Centred on the 28 px circles.
                    padding: const EdgeInsets.only(top: 13.5),
                    child: Container(height: 1, color: i <= current ? p.accent : p.border),
                  ),
                ),
              _Step(label: _steps[i].$1, icon: _steps[i].$2, state: _state(i)),
            ],
          ],
        ),
      ),
    );
  }

  _StepState _state(int i) => i < current
      ? _StepState.done
      : i == current
          ? _StepState.current
          : _StepState.upcoming;
}

enum _StepState { done, current, upcoming }

class _Step extends StatelessWidget {
  const _Step({required this.label, required this.icon, required this.state});

  final String label;
  final IconData icon;
  final _StepState state;

  @override
  Widget build(BuildContext context) {
    final p = UrdumePalette.of(context);
    final (bg, fg, border) = switch (state) {
      _StepState.done => (p.accent, p.textInverse, p.accent),
      _StepState.current => (p.accentSubtle, p.accentHover, p.accent),
      _StepState.upcoming => (p.surface, p.textMuted, p.border),
    };
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 28,
          height: 28,
          decoration: BoxDecoration(color: bg, shape: BoxShape.circle, border: Border.all(color: border)),
          child: Center(
            child: UrdumeIcon(state == _StepState.done ? LucideIcons.check : icon, size: UrdumeIconSize.sm, color: fg),
          ),
        ),
        const SizedBox(height: UrdumeTokens.space1),
        Text(
          label,
          style: TextStyle(
            fontSize: UrdumeTokens.textXs,
            fontWeight: state == _StepState.current ? FontWeight.w600 : FontWeight.w500,
            color: state == _StepState.upcoming ? p.textMuted : p.text,
          ),
        ),
      ],
    );
  }
}
