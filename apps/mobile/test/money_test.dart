import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:vintem_wallet/money.dart';

void main() {
  group('formatBrl', () {
    test('formats zero', () => expect(formatBrl(0), 'R\$ 0,00'));
    test('formats cents', () => expect(formatBrl(5), 'R\$ 0,05'));
    test('groups thousands', () => expect(formatBrl(150000), 'R\$ 1.500,00'));
    test('formats millions', () => expect(formatBrl(123456789), 'R\$ 1.234.567,89'));
    test('uses a plain space after the symbol', () {
      expect(formatBrl(100).contains(' '), isFalse);
    });
    test('formats negatives with a leading minus', () => expect(formatBrl(-1234), '-R\$ 12,34'));
  });

  group('AmountInputFormatter', () {
    TextEditingValue type(String text) => AmountInputFormatter().formatEditUpdate(
          TextEditingValue.empty,
          TextEditingValue(text: text, selection: TextSelection.collapsed(offset: text.length)),
        );

    test('one digit is one cent', () => expect(type('1').text, '0,01'));
    test('digits fill from the right', () => expect(type('12345').text, '123,45'));
    test('groups thousands', () => expect(type('123456789').text, '1.234.567,89'));
    test('drops non-digits', () => expect(type('1a2,3').text, '1,23'));
    test('caps at nine digits', () => expect(type('1234567890').text, '1.234.567,89'));
    test('empty stays empty', () => expect(type('').text, ''));
    test('keeps the cursor at the end', () {
      final value = type('12345');
      expect(value.selection.baseOffset, value.text.length);
    });
  });

  group('parseAmount', () {
    test('reads formatted text as cents', () => expect(parseAmount('1.234,56'), 123456));
    test('empty is zero', () => expect(parseAmount(''), 0));
  });
}
