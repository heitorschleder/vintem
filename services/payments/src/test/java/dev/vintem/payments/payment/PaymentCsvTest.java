package dev.vintem.payments.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PaymentCsvTest {

    @Test
    void quotesFieldsWithCommasQuotesAndLineBreaks() {
        assertThat(PaymentCsv.field("a,b")).isEqualTo("\"a,b\"");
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
        assertThat(PaymentCsv.field("=a,b")).isEqualTo("\"'=a,b\"");
    }

    @Test
    void writesAmountsAsDecimalsWithADot() {
        assertThat(PaymentCsv.amount(1234)).isEqualTo("12.34");
        assertThat(PaymentCsv.amount(5)).isEqualTo("0.05");
        assertThat(PaymentCsv.amount(0)).isEqualTo("0.00");
        assertThat(PaymentCsv.amount(123456789)).isEqualTo("1234567.89");
    }
}
