import 'package:flutter/services.dart';
import 'package:intl/intl.dart';

/// Money is integer minor units (centavos) everywhere in the app; no doubles.

final _reais = NumberFormat.decimalPattern('pt_BR');

/// `150000` -> `R$ 1.500,00`. Uses a plain space after the symbol.
String formatBrl(int minor) {
  final sign = minor < 0 ? '-' : '';
  return '${sign}R\$ ${formatAmount(minor.abs())}';
}

/// `150000` -> `1.500,00` (no symbol), as shown in the amount field.
String formatAmount(int minor) {
  assert(minor >= 0);
  final cents = (minor % 100).toString().padLeft(2, '0');
  return '${_reais.format(minor ~/ 100)},$cents';
}

/// Reads the digits of an amount field as centavos: `1.234,56` -> `123456`.
int parseAmount(String text) {
  final digits = text.replaceAll(RegExp(r'\D'), '');
  return digits.isEmpty ? 0 : int.parse(digits);
}

/// Amount entry as on a till: digits fill from the right, so typing `1` gives
/// `0,01` and `12345` gives `123,45`. An edit that would exceed nine digits
/// is refused.
class AmountInputFormatter extends TextInputFormatter {
  static const maxDigits = 9;

  @override
  TextEditingValue formatEditUpdate(TextEditingValue oldValue, TextEditingValue newValue) {
    final digits = newValue.text.replaceAll(RegExp(r'\D'), '');
    // Refuse the edit rather than cut it: cutting a pasted amount would
    // silently turn R$ 12.345.678,90 into R$ 1.234.567,89.
    if (digits.length > maxDigits) return oldValue;
    final minor = digits.isEmpty ? 0 : int.parse(digits);
    final text = minor == 0 ? '' : formatAmount(minor);
    return TextEditingValue(text: text, selection: TextSelection.collapsed(offset: text.length));
  }
}
