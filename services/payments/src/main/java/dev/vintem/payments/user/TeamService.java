package dev.vintem.payments.user;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.merchant.MerchantRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A merchant's dashboard users and pending invites. Invite links are shown once to whoever created them; the
 * sandbox sends no e-mail (ADR 0021).
 */
@Service
public class TeamService {

    /** An invite as returned once, at creation: the only response that carries {@code token}. */
    public record IssuedInvite(UUID id, String email, Role role, Instant expiresAt, String token) {}

    public record Team(List<MerchantUser> members, List<Invite> invites) {}

    public record Preview(String merchantName, String email, Role role, Instant expiresAt) {}

    static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository users;
    private final InviteRepository invites;
    private final MerchantRepository merchants;
    private final SessionService sessions;
    private final BCryptPasswordEncoder passwords;
    private final UserProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TeamService(UserRepository users, InviteRepository invites, MerchantRepository merchants,
            SessionService sessions, BCryptPasswordEncoder passwords, UserProperties properties, TransactionTemplate tx,
            Clock clock) {
        this.users = users;
        this.invites = invites;
        this.merchants = merchants;
        this.sessions = sessions;
        this.passwords = passwords;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
    }

    public Team team(UUID merchantId) {
        return new Team(users.listByMerchant(merchantId), invites.listLive(merchantId, clock.instant()));
    }

    /**
     * Creates an invite, replacing a pending one for the same address. Joins the caller's transaction, so the
     * operator API can create a merchant and its owner's invite together.
     *
     * @param invitedBy the owner who sent it, or {@code null} for the operator
     */
    public IssuedInvite invite(UUID merchantId, UUID invitedBy, String email, Role role) {
        String normalized = UserTokens.normalizeEmail(email);
        return tx.execute(status -> {
            if (users.emailExists(normalized)) {
                throw PaymentException.emailTaken(normalized);
            }
            Instant now = clock.instant();
            String token = UserTokens.invite();
            var invite = new Invite(UUID.randomUUID(), merchantId, normalized, role, now, now.plus(properties.inviteTtl()));
            invites.replace(invite, UserTokens.hash(token), invitedBy);
            return new IssuedInvite(invite.id(), invite.email(), invite.role(), invite.expiresAt(), token);
        });
    }

    public void revokeInvite(UUID merchantId, UUID inviteId) {
        if (!invites.delete(merchantId, inviteId)) {
            throw PaymentException.inviteNotFound();
        }
    }

    /** Deletes the user and, by cascade, their sessions. A merchant always keeps one owner. */
    public void removeMember(UUID merchantId, UUID userId) {
        tx.executeWithoutResult(status -> {
            List<MerchantUser> team = users.lockByMerchant(merchantId);
            MerchantUser target = team.stream().filter(user -> user.id().equals(userId)).findFirst()
                    .orElseThrow(() -> PaymentException.memberNotFound(userId));
            long owners = team.stream().filter(user -> user.role() == Role.OWNER).count();
            if (target.role() == Role.OWNER && owners == 1) {
                throw PaymentException.lastOwner();
            }
            users.delete(userId);
        });
    }

    public Preview preview(String token) {
        if (!UserTokens.looksLikeInvite(token)) {
            throw PaymentException.inviteNotFound();
        }
        Invite invite = invites.findLive(UserTokens.hash(token), clock.instant()).orElseThrow(PaymentException::inviteNotFound);
        Merchant merchant = merchants.findById(invite.merchantId()).orElseThrow(PaymentException::inviteNotFound);
        return new Preview(merchant.name(), invite.email(), invite.role(), invite.expiresAt());
    }

    /** Creates the user, deletes the invite and signs the new user in, all in one transaction. */
    public SessionService.Created accept(String token, String name, String password) {
        if (!UserTokens.looksLikeInvite(token)) {
            throw PaymentException.inviteNotFound();
        }
        // BCrypt reads 72 bytes at most and refuses longer input; a 400-level answer beats a 500.
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw PaymentException.validation("password can have at most " + MAX_PASSWORD_BYTES + " bytes in UTF-8");
        }
        String passwordHash = passwords.encode(password);
        return tx.execute(status -> {
            Invite invite = invites.lockLive(UserTokens.hash(token), clock.instant())
                    .orElseThrow(PaymentException::inviteNotFound);
            var user = new MerchantUser(UUID.randomUUID(), invite.merchantId(), invite.email(), name.strip(), invite.role(),
                    clock.instant());
            if (!users.insert(user, passwordHash)) {
                throw PaymentException.emailTaken(invite.email());
            }
            invites.delete(invite.merchantId(), invite.id());
            return sessions.start(user);
        });
    }
}
