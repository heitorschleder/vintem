package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.pix.BrCode;
import dev.vintem.wallet.StubPayments;
import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PixCodeApiTest extends WalletTestBase {

    static final String ANA_RANDOM_KEY = "3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60";
    /** The key the payments service writes into its merchant charges; no wallet holder owns it. */
    static final String PAYMENTS_CHARGE_KEY = "7d9f0335-8dcc-4054-9bf9-0dbd61d36906";

    WalletApi ana;
    WalletApi bruno;

    @BeforeEach
    void signIn() {
        ana = as(ANA_DOCUMENT);
        bruno = as(BRUNO_DOCUMENT);
    }

    @Test
    void codeWithoutAmountUsesTheRandomKeyAndReadsBack() {
        var created = ana.post("/pix/codes", null, Map.of());

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String copyPaste = created.getBody().get("copyPaste").asText();
        assertThat(created.getBody().get("key").asText()).isEqualTo(ANA_RANDOM_KEY);
        BrCode.Parsed parsed = BrCode.parse(copyPaste);
        assertThat(parsed.key()).isEqualTo(ANA_RANDOM_KEY);
        assertThat(parsed.name()).isEqualTo("Ana Lima");
        assertThat(parsed.city()).isEqualTo("SAO PAULO");
        assertThat(parsed.amountMinor()).isNull();

        JsonNode read = read(bruno, copyPaste).getBody();

        assertThat(read.get("key").asText()).isEqualTo(ANA_RANDOM_KEY);
        assertThat(read.get("amountMinor").isNull()).isTrue();
        assertThat(read.at("/recipient/name").asText()).isEqualTo("Ana Lima");
        assertThat(read.at("/recipient/maskedDocument").asText()).isEqualTo("***.982.247-**");
    }

    @Test
    void codeWithAmountAndChosenKeyReadsBack() {
        var created = bruno.post("/pix/codes", null, Map.of("key", "Bruno.Souza@example.com", "amountMinor", 1_234));

        assertThat(created.getBody().get("key").asText()).isEqualTo("bruno.souza@example.com");
        JsonNode read = read(ana, created.getBody().get("copyPaste").asText()).getBody();

        assertThat(read.get("key").asText()).isEqualTo("bruno.souza@example.com");
        assertThat(read.get("amountMinor").asLong()).isEqualTo(1_234);
        assertThat(read.at("/recipient/name").asText()).isEqualTo("Bruno Souza");
    }

    @Test
    void keyOfAnotherHolderIs422() {
        var response = ana.post("/pix/codes", null, Map.of("key", "bruno.souza@example.com"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
    }

    @Test
    void nonPositiveAmountIs422() {
        var response = ana.post("/pix/codes", null, Map.of("amountMinor", 0));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
    }

    @Test
    void malformedOrCorruptedCodeIsInvalid() {
        String valid = BrCode.staticPayload(ANA_RANDOM_KEY, "Ana Lima", "SAO PAULO", 500L);
        String wrongCrc = valid.substring(0, valid.length() - 1) + (valid.endsWith("0") ? "1" : "0");

        for (String code : new String[] {"hello", wrongCrc, valid.substring(0, 30)}) {
            var response = read(bruno, code);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("invalid-pix-code"));
        }
    }

    @Test
    void codeWithAZeroAmountIsInvalid() {
        var response = read(bruno, BrCode.staticPayload(ANA_RANDOM_KEY, "Ana Lima", "SAO PAULO", 0L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("invalid-pix-code"));
    }

    @Test
    void codeAboveThePerPixLimitIsRefusedWhenRead() {
        var response = read(bruno, BrCode.staticPayload(ANA_RANDOM_KEY, "Ana Lima", "SAO PAULO", 500_001L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("limit-exceeded"));
        assertThat(response.getBody().get("maxAmountMinor").asLong()).isEqualTo(500_000);
    }

    @Test
    void codeForAKeyNoHolderOwnsIs404() {
        String code = BrCode.payload("0d6c2f1e-2b8a-4c4e-9a51-6f0d3b7e9c12", "Someone", "SAO PAULO", 1_000, "TX0000000000000000000001");

        var response = read(ana, code);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("pix-key-not-found"));
    }

    @Test
    void holderCodeIsATransfer() {
        String copyPaste = bruno.post("/pix/codes", null, Map.of()).getBody().get("copyPaste").asText();

        JsonNode read = read(ana, copyPaste).getBody();

        assertThat(read.get("kind").asText()).isEqualTo("TRANSFER");
        assertThat(read.get("charge").isNull()).isTrue();
    }

    @Test
    void readsAMerchantChargeCode() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 4_590);
        // Payments writes one sandbox name into every code; the wallet shows the merchant's own name.
        String code = BrCode.payload(PAYMENTS_CHARGE_KEY, "VINTEM SANDBOX", "SAO PAULO", 4_590, StubPayments.txid(charge));

        var response = read(ana, code);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode read = response.getBody();
        assertThat(read.get("kind").asText()).isEqualTo("CHARGE");
        assertThat(read.get("key").asText()).isEqualTo(PAYMENTS_CHARGE_KEY);
        assertThat(read.get("amountMinor").asLong()).isEqualTo(4_590);
        assertThat(read.get("recipient").isNull()).isTrue();
        assertThat(read.at("/charge/txid").asText()).isEqualTo(StubPayments.txid(charge));
        assertThat(read.at("/charge/merchantName").asText()).isEqualTo("Padaria Central (sample)");
        assertThat(read.at("/charge/amountMinor").asLong()).isEqualTo(4_590);
        assertThat(read.at("/charge/status").asText()).isEqualTo("PENDING");
        assertThat(read.at("/charge/expiresAt").asText()).isNotBlank();
    }

    @Test
    void expiredChargeCodeReadsWithItsStatus() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000, java.time.Instant.now().minusSeconds(5));
        String code = BrCode.payload(PAYMENTS_CHARGE_KEY, "VINTEM SANDBOX", "SAO PAULO", 1_000, StubPayments.txid(charge));

        JsonNode read = read(ana, code).getBody();

        assertThat(read.at("/charge/status").asText()).isEqualTo("EXPIRED");
    }

    @Test
    void chargeCodeUnknownAtPaymentsIs404ChargeNotFound() {
        String code = BrCode.payload(PAYMENTS_CHARGE_KEY, "VINTEM SANDBOX", "SAO PAULO", 1_000, "TX0000000000000000000002");

        var response = read(ana, code);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("charge-not-found"));
    }

    @Test
    void chargeCodeWhilePaymentsRefusesTheWalletIs503NotA500() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        PAYMENTS.rejectToken(true);

        var response = read(ana, BrCode.payload(PAYMENTS_CHARGE_KEY, "VINTEM SANDBOX", "SAO PAULO", 1_000, StubPayments.txid(charge)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(problemType(response)).isEqualTo(problem("payments-unavailable"));
    }

    @Test
    void chargeCodeWhilePaymentsIsDownIs503() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        PAYMENTS.down(true);

        var response = read(ana, BrCode.payload(PAYMENTS_CHARGE_KEY, "VINTEM SANDBOX", "SAO PAULO", 1_000, StubPayments.txid(charge)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(problemType(response)).isEqualTo(problem("payments-unavailable"));
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("2");
    }

    @Test
    void codesNeedASession() {
        assertThat(api().post("/pix/codes", null, Map.of()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(api().post("/pix/codes/read", null, Map.of("copyPaste", "x")).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static ResponseEntity<JsonNode> read(WalletApi api, String copyPaste) {
        return api.post("/pix/codes/read", null, Map.of("copyPaste", copyPaste));
    }
}
