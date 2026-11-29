package dev.vintem.pix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class BrCodeTest {

    static final String KEY = "7d9f0335-8dcc-4054-9bf9-0dbd61d36906";
    static final String TXID = "ABCDEFGHIJKLMNOPQRSTUVWXY";

    @Test
    void crcMatchesTheCcittFalseCheckValue() {
        assertThat(BrCode.crc16("123456789")).isEqualTo("29B1");
    }

    @Test
    void buildsAStaticPayloadWithAmountAndTxid() {
        String payload = BrCode.payload(KEY, "VINTEM SANDBOX", "SAO PAULO", 1234, TXID);

        assertThat(payload).startsWith("000201");
        assertThat(payload).contains("26580014br.gov.bcb.pix0136" + KEY);
        assertThat(payload).contains("52040000", "5303986", "540512.34", "5802BR", "5914VINTEM SANDBOX", "6009SAO PAULO");
        assertThat(payload).contains("62290525" + TXID);
        String body = payload.substring(0, payload.length() - 4);
        assertThat(body).endsWith("6304");
        assertThat(payload).endsWith(BrCode.crc16(body));
    }

    @Test
    void truncatesNameAndCityToTheirFieldLimits() {
        String payload = BrCode.payload(KEY, "PADARIA CENTRAL DO BAIRRO LTDA", "SAO JOSE DOS CAMPOS", 100, TXID);

        assertThat(payload).contains("5925PADARIA CENTRAL DO BAIRR", "6015SAO JOSE DOS CA", "54041.00");
    }

    @Test
    void staticPayloadWithoutAmountHasNoField54() {
        String payload = BrCode.staticPayload("ana.lima@example.com", "Ana Lima", "SAO PAULO", null);

        assertThat(payload).startsWith("000201");
        assertThat(payload).contains("0014br.gov.bcb.pix0120ana.lima@example.com", "5908Ana Lima", "62070503***");
        assertThat(BrCode.parse(payload).amountMinor()).isNull();
        assertThat(payload).doesNotContain("5303986" + "54");
    }

    @Test
    void staticPayloadWithAmountHasField54() {
        String payload = BrCode.staticPayload("ana.lima@example.com", "Ana Lima", "SAO PAULO", 1050L);

        assertThat(payload).contains("540510.50");
    }

    @Test
    void parseRoundTripsDynamicAndStatic() {
        assertThat(BrCode.parse(BrCode.payload(KEY, "VINTEM SANDBOX", "SAO PAULO", 1230, TXID)))
                .isEqualTo(new BrCode.Parsed(KEY, 1230L, "VINTEM SANDBOX", "SAO PAULO", TXID));
        assertThat(BrCode.parse(BrCode.staticPayload("+5511987650001", "Ana Lima", "SAO PAULO", 99L)))
                .isEqualTo(new BrCode.Parsed("+5511987650001", 99L, "Ana Lima", "SAO PAULO", "***"));
        assertThat(BrCode.parse(BrCode.staticPayload("+5511987650001", "Ana Lima", "SAO PAULO", null)))
                .isEqualTo(new BrCode.Parsed("+5511987650001", null, "Ana Lima", "SAO PAULO", "***"));
    }

    @Test
    void parseIgnoresSurroundingWhitespace() {
        String payload = BrCode.payload(KEY, "VINTEM SANDBOX", "SAO PAULO", 1230, TXID);

        assertThat(BrCode.parse("  " + payload + "\n").key()).isEqualTo(KEY);
    }

    @Test
    void parseRejectsWrongCrc() {
        String payload = BrCode.payload(KEY, "VINTEM SANDBOX", "SAO PAULO", 1230, TXID);
        char last = payload.charAt(payload.length() - 1);
        String flipped = payload.substring(0, payload.length() - 1) + (last == '0' ? '1' : '0');

        assertThatThrownBy(() -> BrCode.parse(flipped)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CRC");
    }

    @Test
    void parseRejectsTruncatedField() {
        String payload = BrCode.payload(KEY, "VINTEM SANDBOX", "SAO PAULO", 1230, TXID);

        assertThatThrownBy(() -> BrCode.parse(payload.substring(0, 40))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BrCode.parse("hello")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BrCode.parse("")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseRejectsNonPixGui() {
        String body = "000201" + "2627" + "0009com.other" + "0110someone123" + "52040000" + "5303986" + "5802BR"
                + "5903Foo" + "6009SAO PAULO" + "6304";
        String payload = body + BrCode.crc16(body);

        assertThatThrownBy(() -> BrCode.parse(payload)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pix");
    }

    @Test
    void parseRejectsMissingKey() {
        String body = "000201" + "2618" + "0014br.gov.bcb.pix" + "52040000" + "5303986" + "5802BR"
                + "5903Foo" + "6009SAO PAULO" + "6304";
        String payload = body + BrCode.crc16(body);

        assertThatThrownBy(() -> BrCode.parse(payload)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("key");
    }

    @Test
    void parseRejectsMalformedAmount() {
        String body = "000201" + "2625" + "0014br.gov.bcb.pix" + "0103abc" + "52040000" + "5303986" + "54031,5" + "5802BR"
                + "5903Foo" + "6009SAO PAULO" + "6304";
        String payload = body + BrCode.crc16(body);

        assertThatThrownBy(() -> BrCode.parse(payload)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseRejectsAZeroAmount() {
        String payload = BrCode.staticPayload("abc", "Foo", "SAO PAULO", 0L);

        assertThatThrownBy(() -> BrCode.parse(payload)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("amount");
    }

    @Test
    void parseRejectsACurrencyOtherThanReal() {
        String body = "000201" + "2625" + "0014br.gov.bcb.pix" + "0103abc" + "52040000" + "5303840" + "54041.00" + "5802BR"
                + "5903Foo" + "6009SAO PAULO" + "6304";
        String payload = body + BrCode.crc16(body);

        assertThatThrownBy(() -> BrCode.parse(payload)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("986");
    }

    @Test
    void parseAcceptsACodeWithoutCurrency() {
        String body = "000201" + "2625" + "0014br.gov.bcb.pix" + "0103abc" + "52040000" + "54041.00" + "5802BR"
                + "5903Foo" + "6009SAO PAULO" + "6304";
        String payload = body + BrCode.crc16(body);

        assertThat(BrCode.parse(payload).amountMinor()).isEqualTo(100);
    }
}
