package dev.vintem.payments.user;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The merchant's dashboard users. Needs a dashboard session: API keys are for servers and cannot add people.
 * Viewers can list the team; only owners change it ({@code MerchantAuthFilter}).
 */
@RestController
@RequestMapping("/team")
@Tag(name = "Dashboard users", description = "Sign in people to the merchant dashboard, invite and remove them.")
public class TeamController {

    public record InviteRequest(@NotBlank @Email @Size(max = 254) String email, @NotNull Role role) {}

    public record MemberView(UUID id, String name, String email, Role role, Instant createdAt, boolean you) {}

    public record InviteView(UUID id, String email, Role role, Instant createdAt, Instant expiresAt) {}

    public record TeamView(List<MemberView> members, List<InviteView> invites) {}

    private final TeamService team;

    public TeamController(TeamService team) {
        this.team = team;
    }

    @GetMapping
    public TeamView list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Parameter(hidden = true) @RequestAttribute(CurrentMerchant.CALLER) CurrentMerchant.Caller caller) {
        UUID me = user(caller).userId();
        var current = team.team(merchant.id());
        return new TeamView(
                current.members().stream()
                        .map(u -> new MemberView(u.id(), u.name(), u.email(), u.role(), u.createdAt(), u.id().equals(me)))
                        .toList(),
                current.invites().stream()
                        .map(i -> new InviteView(i.id(), i.email(), i.role(), i.createdAt(), i.expiresAt()))
                        .toList());
    }

    @PostMapping("/invites")
    @ResponseStatus(HttpStatus.CREATED)
    public TeamService.IssuedInvite invite(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Parameter(hidden = true) @RequestAttribute(CurrentMerchant.CALLER) CurrentMerchant.Caller caller,
            @Valid @RequestBody InviteRequest request) {
        return team.invite(merchant.id(), user(caller).userId(), request.email(), request.role());
    }

    @DeleteMapping("/invites/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeInvite(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Parameter(hidden = true) @RequestAttribute(CurrentMerchant.CALLER) CurrentMerchant.Caller caller,
            @PathVariable UUID id) {
        user(caller);
        team.revokeInvite(merchant.id(), id);
    }

    @DeleteMapping("/members/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Parameter(hidden = true) @RequestAttribute(CurrentMerchant.CALLER) CurrentMerchant.Caller caller,
            @PathVariable UUID id) {
        user(caller);
        team.removeMember(merchant.id(), id);
    }

    private static CurrentMerchant.Caller.User user(CurrentMerchant.Caller caller) {
        if (caller instanceof CurrentMerchant.Caller.User user) {
            return user;
        }
        throw PaymentException.forbidden("managing the team needs a dashboard user; API keys are for servers");
    }
}
