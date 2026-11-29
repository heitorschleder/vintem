package dev.vintem.wallet.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.wallet.error.ProblemHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resolves {@code Authorization: Bearer <session token>} to a holder. Sign-in ({@code POST /sessions}),
 * health ({@code /actuator}) and CORS preflight requests pass through.
 */
@Component
public class SessionAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final SessionRepository sessions;
    private final ObjectMapper json;
    private final Clock clock;

    public SessionAuthFilter(SessionRepository sessions, ObjectMapper json, Clock clock) {
        this.sessions = sessions;
        this.json = json;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod();
        return (path.equals("/sessions") && method.equals(HttpMethod.POST.name()))
                || method.equals(HttpMethod.OPTIONS.name())
                || path.startsWith("/actuator/")
                || path.equals("/error");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<SessionRepository.Active> session = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .filter(SessionTokens::looksValid)
                .flatMap(token -> sessions.findActive(SessionTokens.hash(token), clock.instant()));
        if (session.isEmpty()) {
            reject(response);
            return;
        }
        request.setAttribute(CurrentHolder.ATTRIBUTE, session.get().holder());
        request.setAttribute(CurrentHolder.SESSION, session.get().sessionId());
        chain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        var problem = ProblemHandler.problem(HttpStatus.UNAUTHORIZED, "unauthenticated",
                "sign in and send the session token as 'Authorization: Bearer vw_...'; it may have expired or been signed out");
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), problem);
    }
}
