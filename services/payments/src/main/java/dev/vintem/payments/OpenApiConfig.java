package dev.vintem.payments;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The OpenAPI document served at {@code /v3/api-docs}. The server URL is fixed (not taken from the
 * request) so the document is the same in tests, compose and CI, and the committed copy in
 * {@code docs/openapi/payments.json} can be compared with it (structurally, key order ignored; ADR 0016).
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    static final String API_KEY = "apiKey";
    static final String ADMIN_TOKEN = "adminToken";
    static final String PROBLEM = "Problem";
    static final String PROBLEM_JSON = "application/problem+json";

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

    /**
     * What springdoc cannot infer: every error is a problem document (the {@code ProblemHandler}
     * advice and the API key filter), the operator, sandbox and public payment-link paths use their own security (or
     * none), and tags
     * are sorted.
     */
    @Bean
    OpenApiCustomizer problemsAndSecurity() {
        return openApi -> {
            openApi.getComponents().addSchemas(PROBLEM, problemSchema());
            // springdoc collects tags in bean order, which can change between runs; the committed copy must not.
            if (openApi.getTags() != null) {
                openApi.getTags().sort(Comparator.comparing(Tag::getName));
            }
            openApi.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
                operation.getResponses().addApiResponse("default", new ApiResponse()
                        .description("Error, as an RFC 9457 problem document")
                        .content(new Content().addMediaType(PROBLEM_JSON,
                                new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM)))));
                if (path.startsWith("/admin/")) {
                    operation.setSecurity(List.of(new SecurityRequirement().addList(ADMIN_TOKEN)));
                } else if (path.startsWith("/sandbox/") || path.startsWith("/public/")) {
                    operation.setSecurity(new ArrayList<>());
                }
            }));
        };
    }

    @SuppressWarnings("rawtypes")
    private static Schema problemSchema() {
        return new ObjectSchema()
                .description("RFC 9457 problem details. `type` names the error, e.g. "
                        + "`https://vintem.dev/problems/idempotency-conflict`.")
                .addProperty("type", new StringSchema().format("uri"))
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema().format("int32"))
                .addProperty("detail", new StringSchema())
                .addProperty("instance", new StringSchema().format("uri"))
                .required(List.of("type", "title", "status"));
    }
}
