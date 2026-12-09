package dev.vintem.payments.merchant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.vintem.payments.error.ProblemHandler;
import dev.vintem.payments.sample.SampleHistory;
import dev.vintem.payments.sample.SampleHistoryRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MerchantControllerTest {

    /** The key row is gone between the auth filter and the controller's query (revoked rows stay, so only a delete does this). */
    private final ApiKeyRepository keyRowGone = new ApiKeyRepository(null) {
        @Override
        Optional<UUID> idByHash(String secretHash) {
            return Optional.empty();
        }
    };

    private final SampleHistoryRepository noSamples = new SampleHistoryRepository(null) {
        @Override
        public Optional<SampleHistory> find(UUID merchantId) {
            return Optional.empty();
        }
    };

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new MerchantController(keyRowGone, null, noSamples))
            .setControllerAdvice(new ProblemHandler())
            .build();

    @Test
    void keyRowGoneAfterAuthenticationIs401() throws Exception {
        var merchant = new Merchant(UUID.randomUUID(), "Test merchant", UUID.randomUUID(), Instant.now());

        mvc.perform(get("/merchant")
                        .requestAttr(CurrentMerchant.ATTRIBUTE, merchant)
                        .requestAttr(CurrentMerchant.CALLER, new CurrentMerchant.Caller.ApiKey("hash-of-a-deleted-key")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.type").value("https://vintem.dev/problems/unauthenticated"))
                .andExpect(jsonPath("$.detail").value("send a valid API key as 'Authorization: Bearer vk_test_...'"));
    }
}
