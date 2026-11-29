package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.pix.BrCode;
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
        String charge = BrCode.payload(PAYMENTS_CHARGE_KEY, "Padaria Central", "SAO PAULO", 1_000, "TX0000000000000000000001");

        var response = read(ana, charge);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("pix-key-not-found"));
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
