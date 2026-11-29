package dev.vintem.pix;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds and reads the Pix "copy and paste" payload: an EMV merchant-presented QR code (BR Code).
 * Each field is {@code id + two-digit length + value}; the payload ends with field 63, a
 * CRC16/CCITT-FALSE over everything before its value.
 */
public final class BrCode {

    /** What a payload asks for. {@code amountMinor} is null when the payer chooses the amount. */
    public record Parsed(String key, Long amountMinor, String name, String city, String txid) {}

    private static final String PIX_GUI = "br.gov.bcb.pix";
    /** Transaction id of a static code that is not tied to one charge. */
    private static final String NO_TXID = "***";
    private static final int MAX_NAME = 25;
    private static final int MAX_CITY = 15;
    private static final String CRC_FIELD = "6304";
    /** ISO 4217 numeric code of the Brazilian real, the only currency of Pix. */
    private static final String REAL = "986";

    private BrCode() {}

    /** A dynamic charge: fixed amount and the charge's transaction id. */
    public static String payload(String key, String name, String city, long amountMinor, String txid) {
        return build(key, name, city, amountMinor, txid);
    }

    /** A static code for receiving: the amount is optional and the transaction id is {@code ***}. */
    public static String staticPayload(String key, String name, String city, Long amountMinorOrNull) {
        return build(key, name, city, amountMinorOrNull, NO_TXID);
    }

    /**
     * Reads a payload. Throws {@link IllegalArgumentException} when the TLV structure is broken, the
     * CRC does not match, the code is not a Pix code with a key, its currency (field 53, optional) is
     * not the real (986), or its amount is zero.
     */
    public static Parsed parse(String payload) {
        if (payload == null) {
            throw new IllegalArgumentException("BR Code is empty");
        }
        String code = payload.strip();
        if (code.length() < 8 || !code.startsWith("000201")) {
            throw new IllegalArgumentException("not a BR Code: it must start with 000201");
        }
        int crcAt = code.length() - 4;
        if (!code.startsWith(CRC_FIELD, crcAt - CRC_FIELD.length())) {
            throw new IllegalArgumentException("BR Code does not end with a CRC field");
        }
        if (!crc16(code.substring(0, crcAt)).equalsIgnoreCase(code.substring(crcAt))) {
            throw new IllegalArgumentException("BR Code CRC does not match its content");
        }
        Map<String, String> fields = fields(code.substring(0, crcAt - CRC_FIELD.length()));
        Map<String, String> account = fields.containsKey("26") ? fields(fields.get("26")) : Map.of();
        if (!PIX_GUI.equalsIgnoreCase(account.get("00"))) {
            throw new IllegalArgumentException("BR Code is not a Pix code (" + PIX_GUI + " missing)");
        }
        String key = account.get("01");
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Pix code has no key");
        }
        String currency = fields.get("53");
        if (currency != null && !currency.equals(REAL)) {
            throw new IllegalArgumentException("Pix code currency " + currency + " is not the real (" + REAL + ")");
        }
        String txid = fields.containsKey("62") ? fields(fields.get("62")).get("05") : null;
        return new Parsed(key, amount(fields.get("54")), fields.get("59"), fields.get("60"), txid);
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

    private static String build(String key, String name, String city, Long amountMinor, String txid) {
        String body = field("00", "01")
                + field("26", field("00", PIX_GUI) + field("01", key))
                + field("52", "0000")
                + field("53", REAL)
                + (amountMinor == null ? "" : field("54", formatAmount(amountMinor)))
                + field("58", "BR")
                + field("59", truncate(name, MAX_NAME))
                + field("60", truncate(city, MAX_CITY))
                + field("62", field("05", txid))
                + CRC_FIELD;
        return body + crc16(body);
    }

    private static Map<String, String> fields(String data) {
        Map<String, String> fields = new LinkedHashMap<>();
        int at = 0;
        while (at < data.length()) {
            if (at + 4 > data.length()) {
                throw new IllegalArgumentException("BR Code field at position " + at + " is truncated");
            }
            String id = data.substring(at, at + 2);
            int length = digits(data.substring(at + 2, at + 4), "length of field " + id);
            int end = at + 4 + length;
            if (end > data.length()) {
                throw new IllegalArgumentException("BR Code field " + id + " is longer than the payload");
            }
            fields.put(id, data.substring(at + 4, end));
            at = end;
        }
        return fields;
    }

    /** "12.30" → 1230, parsed from its digits so no floating point is involved. */
    private static Long amount(String value) {
        if (value == null) {
            return null;
        }
        if (!value.matches("\\d{1,10}(\\.\\d{1,2})?")) {
            throw new IllegalArgumentException("BR Code amount " + value + " is not a decimal like 12.30");
        }
        String[] parts = value.split("\\.");
        long units = Long.parseLong(parts[0]);
        long cents = parts.length == 1 ? 0 : Long.parseLong(parts[1].length() == 1 ? parts[1] + "0" : parts[1]);
        long minor = units * 100 + cents;
        if (minor == 0) {
            // A code without field 54 lets the payer choose; a zero amount is a malformed code.
            throw new IllegalArgumentException("BR Code amount is zero");
        }
        return minor;
    }

    private static int digits(String value, String what) {
        if (!value.matches("\\d{2}")) {
            throw new IllegalArgumentException("BR Code " + what + " is not two digits");
        }
        return Integer.parseInt(value);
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
