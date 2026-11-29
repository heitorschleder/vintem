package dev.vintem.payments.pix;

import static org.assertj.core.api.Assertions.assertThat;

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
}
