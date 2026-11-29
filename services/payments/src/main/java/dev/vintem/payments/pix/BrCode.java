package dev.vintem.payments.pix;

import java.nio.charset.StandardCharsets;

/**
 * Builds the Pix "copy and paste" payload: an EMV merchant-presented QR code (BR Code) with a fixed
 * amount and a transaction id. Each field is {@code id + two-digit length + value}; the payload ends
 * with field 63, a CRC16/CCITT-FALSE over everything before its value.
 */
public final class BrCode {

    private static final String PIX_GUI = "br.gov.bcb.pix";
    private static final int MAX_NAME = 25;
    private static final int MAX_CITY = 15;

    private BrCode() {}

    public static String payload(String key, String merchantName, String city, long amountMinor, String txid) {
        String body = field("00", "01")
                + field("26", field("00", PIX_GUI) + field("01", key))
                + field("52", "0000")
                + field("53", "986")
                + field("54", formatAmount(amountMinor))
                + field("58", "BR")
                + field("59", truncate(merchantName, MAX_NAME))
                + field("60", truncate(city, MAX_CITY))
                + field("62", field("05", txid))
                + "6304";
        return body + crc16(body);
    }

    static String crc16(String data) {
        int crc = 0xFFFF;
        for (byte b : data.getBytes(StandardCharsets.UTF_8)) {
            crc ^= (b & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
            }
        }
        return String.format("%04X", crc & 0xFFFF);
    }

    private static String field(String id, String value) {
        if (value.length() > 99) {
            throw new IllegalArgumentException("BR Code field " + id + " is longer than 99 characters");
        }
        return id + String.format("%02d", value.length()) + value;
    }

    private static String formatAmount(long amountMinor) {
        return amountMinor / 100 + "." + String.format("%02d", amountMinor % 100);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
