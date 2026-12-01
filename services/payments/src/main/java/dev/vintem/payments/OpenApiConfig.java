package dev.vintem.payments;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The OpenAPI document served at {@code /v3/api-docs}. The server URL is fixed (not taken from the
 * request) so the document is the same in tests, compose and CI, and the committed copy in
 * {@code docs/openapi/payments.json} can be compared byte for byte (ADR 0016).
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    static final String API_KEY = "apiKey";
    static final String ADMIN_TOKEN = "adminToken";

    @Bean
    OpenAPI paymentsOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Vintém Payments API")
                        .version("v1")
                        .description("""
                                Sandbox payments for merchants: Pix charges, card authorize/capture/void/refund, \
                                API keys, webhooks and card risk rules. Amounts are integer minor units \
                                (`amountMinor`, centavos for BRL). Every POST that moves money needs an \
                                `Idempotency-Key`; repeating a key replays the first response. Errors are \
                                RFC 9457 problem documents.""")
                        .license(new License().name("MIT").url("https://opensource.org/license/mit")))
                .servers(List.of(new Server().url("http://localhost:8411").description("Local compose stack")))
                .components(new Components()
                        .addSecuritySchemes(API_KEY, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .description("Merchant API key, `Authorization: Bearer vk_test_...`."))
                        .addSecuritySchemes(ADMIN_TOKEN, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-Admin-Token")
                                .description("Operator token (`PAYMENTS_ADMIN_TOKEN`). Unset, the operator API returns 404.")))
                .addSecurityItem(new SecurityRequirement().addList(API_KEY));
    }
}
