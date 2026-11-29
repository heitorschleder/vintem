package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PixKeyApiTest extends WalletTestBase {

    WalletApi ana;

    @BeforeEach
    void signIn() {
        ana = as(ANA_DOCUMENT);
    }

    @Test
    void findsAHolderByEmailKeyWithAMaskedDocument() {
        var response = ana.get("/pix/keys/bruno.souza@example.com");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body.get("key").asText()).isEqualTo("bruno.souza@example.com");
        assertThat(body.get("type").asText()).isEqualTo("EMAIL");
        assertThat(body.get("name").asText()).isEqualTo("Bruno Souza");
        assertThat(body.get("maskedDocument").asText()).isEqualTo("***.444.777-**");
    }

    @Test
    void findsEveryKeyType() {
        assertThat(ana.get("/pix/keys/11144477735").getBody().get("type").asText()).isEqualTo("CPF");
        assertThat(ana.get("/pix/keys/+5521987650002").getBody().get("type").asText()).isEqualTo("PHONE");
        assertThat(ana.get("/pix/keys/b7e4d2a1-5c3f-4a8e-9d6b-1e2f3a4b5c6d").getBody().get("type").asText()).isEqualTo("RANDOM");
    }

    @Test
    void emailKeysIgnoreCaseAndSurroundingSpaces() {
        var response = ana.get("/pix/keys/ Bruno.Souza@Example.com ");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("key").asText()).isEqualTo("bruno.souza@example.com");
    }

    @Test
    void keysTypedWithPunctuationFindTheStoredKey() {
        for (String typed : new String[] {"111.444.777-35", "(21) 98765-0002", "+55 21 98765-0002", "21 98765 0002",
                "B7E4D2A1-5C3F-4A8E-9D6B-1E2F3A4B5C6D"}) {
            var response = ana.get("/pix/keys/" + typed);

            assertThat(response.getStatusCode()).as(typed).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody().get("name").asText()).as(typed).isEqualTo("Bruno Souza");
        }
        assertThat(ana.get("/pix/keys/111.444.777-35").getBody().get("key").asText()).isEqualTo("11144477735");
        assertThat(ana.get("/pix/keys/(21) 98765-0002").getBody().get("key").asText()).isEqualTo("+5521987650002");
    }

    @Test
    void unknownKeyIs404() {
        var response = ana.get("/pix/keys/nobody@example.com");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("pix-key-not-found"));
    }

    @Test
    void lookupNeedsASession() {
        assertThat(api().get("/pix/keys/bruno.souza@example.com").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
