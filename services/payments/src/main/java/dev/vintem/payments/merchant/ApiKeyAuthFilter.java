package dev.vintem.payments.merchant;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.error.PaymentException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resolves {@code Authorization: Bearer <api key>} to a merchant. Operator ({@code /admin}),
 * sandbox ({@code /sandbox}), wallet service ({@code /wallet-rail}, with its own token), health
 * ({@code /actuator}) and API description ({@code /v3/api-docs}) paths are not merchant APIs and pass through.
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final MerchantRepository merchants;
    private final ApiKeyUsage usage;
    private final ObjectMapper json;

    public ApiKeyAuthFilter(MerchantRepository merchants, ApiKeyUsage usage, ObjectMapper json) {
        this.merchants = merchants;
        this.usage = usage;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/admin/") || path.startsWith("/sandbox/") || path.startsWith("/wallet-rail/")
                || path.startsWith("/actuator/")
                || path.equals("/error") || path.equals("/v3/api-docs") || path.startsWith("/v3/api-docs/")
                || path.equals("/v3/api-docs.yaml");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<String> key = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .filter(ApiKeys::looksValid);
        String hash = key.map(ApiKeys::hash).orElse(null);
        Optional<Merchant> merchant = hash == null ? Optional.empty() : merchants.findByApiKeyHash(hash);
        if (merchant.isEmpty()) {
            reject(response);
            return;
        }
        usage.touch(hash);
        request.setAttribute(CurrentMerchant.ATTRIBUTE, merchant.get());
        request.setAttribute(CurrentMerchant.KEY_HASH, hash);
        chain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                PaymentException.API_KEY_REJECTED);
        problem.setType(URI.create("https://vintem.dev/problems/unauthenticated"));
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), problem);
    }
}
