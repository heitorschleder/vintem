package dev.vintem.payments.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PaymentCsvTest {

    @Test
    void quotesFieldsWithSemicolonsQuotesAndLineBreaks() {
        assertThat(PaymentCsv.field("a;b")).isEqualTo("\"a;b\"");
        // The separator is ';', so a comma (a decimal or a sentence) no longer needs quotes.
        assertThat(PaymentCsv.field("a,b")).isEqualTo("a,b");
        assertThat(PaymentCsv.field("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(PaymentCsv.field("two\nlines")).isEqualTo("\"two\nlines\"");
        assertThat(PaymentCsv.field("plain")).isEqualTo("plain");
        assertThat(PaymentCsv.field(null)).isEmpty();
    }

    @Test
    void neverStartsACellWithAFormulaCharacter() {
        assertThat(PaymentCsv.field("=SUM(A1)")).isEqualTo("'=SUM(A1)");
        assertThat(PaymentCsv.field("+55 11")).isEqualTo("'+55 11");
        assertThat(PaymentCsv.field("-1")).isEqualTo("'-1");
        assertThat(PaymentCsv.field("@cmd")).isEqualTo("'@cmd");
        assertThat(PaymentCsv.field("\tx")).isEqualTo("'\tx");
        assertThat(PaymentCsv.field("=a;b")).isEqualTo("\"'=a;b\"");
    }

    @Test
    void writesAmountsWithADecimalComma() {
        assertThat(PaymentCsv.amount(1234)).isEqualTo("12,34");
        assertThat(PaymentCsv.amount(5)).isEqualTo("0,05");
        assertThat(PaymentCsv.amount(0)).isEqualTo("0,00");
        // No thousands separator: spreadsheets set to pt-BR read 1234567,89 as a number.
        assertThat(PaymentCsv.amount(123456789)).isEqualTo("1234567,89");
    }

    @Test
    void writesLocalDatesDayFirst() {
        var zone = java.time.ZoneId.of("America/Sao_Paulo");
        assertThat(PaymentCsv.dateTime(java.time.Instant.parse("2026-12-08T02:30:05Z"), zone)).isEqualTo("07/12/2026 23:30:05");
        assertThat(PaymentCsv.dateTime(java.time.Instant.parse("2026-01-31T15:00:00Z"), zone)).isEqualTo("31/01/2026 12:00:00");
    }
}
