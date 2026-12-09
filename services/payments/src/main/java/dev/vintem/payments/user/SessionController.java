package dev.vintem.payments.user;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.CurrentMerchant;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Dashboard sign-in. The token goes in {@code Authorization: Bearer vs_...} like an API key (ADR 0021). */
@RestController
@Tag(name = "Dashboard users", description = "Sign in people to the merchant dashboard, invite and remove them.")
public class SessionController {

    public record SignInRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 128) String password) {}

    public record UserView(UUID id, String name, String email, Role role) {
        public static UserView of(MerchantUser user) {
            return new UserView(user.id(), user.name(), user.email(), user.role());
        }
    }

    public record MerchantSummary(UUID id, String name) {}

    public record SessionView(String token, Instant expiresAt, UserView user, MerchantSummary merchant) {
        static SessionView of(SessionService.Created created) {
            return new SessionView(created.token(), created.expiresAt(), UserView.of(created.user()),
                    new MerchantSummary(created.merchant().id(), created.merchant().name()));
        }
    }

    private final SessionService sessions;

    public SessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionView signIn(@Valid @RequestBody SignInRequest request) {
        return SessionView.of(sessions.signIn(request.email(), request.password()));
    }

    @DeleteMapping("/sessions/current")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void signOut(@Parameter(hidden = true) @RequestAttribute(CurrentMerchant.CALLER) CurrentMerchant.Caller caller) {
        if (!(caller instanceof CurrentMerchant.Caller.User user)) {
            throw PaymentException.forbidden("only a dashboard session can sign out; API keys are revoked instead");
        }
        sessions.signOut(user.sessionId());
    }
}
