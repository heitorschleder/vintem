package dev.vintem.payments.merchant;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.user.Role;
import dev.vintem.payments.user.SessionService;
import dev.vintem.payments.user.UserTokens;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resolves {@code Authorization: Bearer <credential>} to a merchant. The credential is an API key (servers) or a
 * dashboard session token ({@code vs_}, ADR 0021). A viewer's session may only read. Operator ({@code /admin}),
 * sandbox ({@code /sandbox}), wallet service ({@code /wallet-rail}, with its own token), health
 * ({@code /actuator}), API description ({@code /v3/api-docs}), sign-in ({@code POST /sessions}) and invite
 * ({@code /invites}) paths and the buyer's side of payment links ({@code /public/}, ADR 0023) are not merchant APIs
 * and pass through.
 */
@Component
public class MerchantAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";
    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    static final String VIEWER_READ_ONLY = "viewers can see the dashboard but not change anything; ask an owner";

    private final MerchantRepository merchants;
    private final ApiKeyUsage usage;
    private final SessionService sessions;
    private final ObjectMapper json;

    public MerchantAuthFilter(MerchantRepository merchants, ApiKeyUsage usage, SessionService sessions, ObjectMapper json) {
        this.merchants = merchants;
        this.usage = usage;
        this.sessions = sessions;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = path(request);
        return path.startsWith("/admin/") || path.startsWith("/sandbox/") || path.startsWith("/wallet-rail/")
                || path.startsWith("/actuator/")
                || path.equals("/error") || path.equals("/v3/api-docs") || path.startsWith("/v3/api-docs/")
                || path.equals("/v3/api-docs.yaml")
                || (path.equals("/sessions") && request.getMethod().equals("POST"))
                || path.startsWith("/invites/") || path.startsWith("/public/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String credential = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .orElse(null);
        if (UserTokens.looksLikeSession(credential)) {
            var session = sessions.resolve(credential).orElse(null);
            Optional<Merchant> merchant = session == null ? Optional.empty() : merchants.findById(session.user().merchantId());
            if (merchant.isEmpty()) {
                reject(response, HttpStatus.UNAUTHORIZED, "unauthenticated", PaymentException.SESSION_REJECTED);
                return;
            }
            Role role = session.user().role();
            if (role == Role.VIEWER && !READ_METHODS.contains(request.getMethod()) && !isSignOut(request)) {
                reject(response, HttpStatus.FORBIDDEN, "forbidden", VIEWER_READ_ONLY);
                return;
            }
            request.setAttribute(CurrentMerchant.ATTRIBUTE, merchant.get());
            request.setAttribute(CurrentMerchant.CALLER,
                    new CurrentMerchant.Caller.User(session.user().id(), session.sessionId(), role));
            chain.doFilter(request, response);
            return;
        }
        String hash = ApiKeys.looksValid(credential) ? ApiKeys.hash(credential) : null;
        Optional<Merchant> merchant = hash == null ? Optional.empty() : merchants.findByApiKeyHash(hash);
        if (merchant.isEmpty()) {
            reject(response, HttpStatus.UNAUTHORIZED, "unauthenticated", PaymentException.API_KEY_REJECTED);
            return;
        }
        usage.touch(hash);
        request.setAttribute(CurrentMerchant.ATTRIBUTE, merchant.get());
        request.setAttribute(CurrentMerchant.KEY_HASH, hash);
        request.setAttribute(CurrentMerchant.CALLER, new CurrentMerchant.Caller.ApiKey(hash));
        chain.doFilter(request, response);
    }

    private static boolean isSignOut(HttpServletRequest request) {
        return request.getMethod().equals("DELETE") && path(request).equals("/sessions/current");
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    private void reject(HttpServletResponse response, HttpStatus status, String slug, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://vintem.dev/problems/" + slug));
        response.setStatus(status.value());
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), problem);
    }
}
