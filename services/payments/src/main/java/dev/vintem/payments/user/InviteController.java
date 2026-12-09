package dev.vintem.payments.user;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public: the invite token in the path is the credential. Unknown, used and expired invites all answer 404. */
@RestController
@Tag(name = "Dashboard users", description = "Sign in people to the merchant dashboard, invite and remove them.")
public class InviteController {

    public record AcceptRequest(@NotBlank @Size(max = 120) String name, @NotNull @Size(min = 10, max = 128) String password) {}

    private final TeamService team;

    public InviteController(TeamService team) {
        this.team = team;
    }

    @GetMapping("/invites/{token}")
    public TeamService.Preview preview(@PathVariable String token) {
        return team.preview(token);
    }

    @PostMapping("/invites/{token}/accept")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionController.SessionView accept(@PathVariable String token, @Valid @RequestBody AcceptRequest request) {
        return SessionController.SessionView.of(team.accept(token, request.name(), request.password()));
    }
}
