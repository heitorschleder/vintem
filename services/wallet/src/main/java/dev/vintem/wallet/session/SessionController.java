package dev.vintem.wallet.session;

import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/sessions")
public class SessionController {

    public record SignInRequest(@NotBlank @Size(max = 32) String document, @NotBlank @Size(max = 200) String password) {}

    public record HolderSummary(UUID id, String name) {}

    public record SessionResponse(String token, Instant expiresAt, HolderSummary holder) {}

    private final SessionService service;

    public SessionController(SessionService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SessionResponse signIn(@Valid @RequestBody SignInRequest request, HttpServletRequest http) {
        // The TCP peer, never X-Forwarded-For: any client can send that header (ADR 0018).
        var created = service.signIn(request.document(), request.password(), http.getRemoteAddr());
        return new SessionResponse(created.token(), created.expiresAt(),
                new HolderSummary(created.holder().id(), created.holder().name()));
    }

    @DeleteMapping("/current")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void signOut(@RequestAttribute(CurrentHolder.SESSION) UUID sessionId) {
        service.signOut(sessionId);
    }
}
