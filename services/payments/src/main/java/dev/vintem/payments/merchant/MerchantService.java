package dev.vintem.payments.merchant;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.ledger.LedgerClient;
import dev.vintem.payments.user.Role;
import dev.vintem.payments.user.TeamService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MerchantService {

    /** An API key as returned once, at creation: the only response that carries {@code key}. */
    public record IssuedKey(UUID id, String label, String hint, Instant createdAt, String key) {}

    /** @param ownerInvite the first owner's invite link, when the operator named one */
    public record CreatedMerchant(Merchant merchant, IssuedKey apiKey, TeamService.IssuedInvite ownerInvite) {}

    private final MerchantRepository merchants;
    private final ApiKeyRepository keys;
    private final LedgerClient ledger;
    private final TeamService team;
    private final TransactionTemplate tx;
    private final Clock clock;

    public MerchantService(MerchantRepository merchants, ApiKeyRepository keys, LedgerClient ledger, TeamService team,
            TransactionTemplate tx, Clock clock) {
        this.team = team;
        this.merchants = merchants;
        this.keys = keys;
        this.ledger = ledger;
        this.tx = tx;
        this.clock = clock;
    }

    /** @param ownerEmail who gets an invite to own the merchant's dashboard; {@code null} for none */
    public CreatedMerchant create(String name, UUID ledgerAccountId, String ownerEmail) {
        boolean validAccount = ledger.account(ledgerAccountId)
                .filter(account -> account.type().equals("LIABILITY") && account.currency().equals("BRL"))
                .isPresent();
        if (!validAccount) {
            throw PaymentException.merchantAccountInvalid(ledgerAccountId);
        }
        return tx.execute(status -> {
            var merchant = new Merchant(UUID.randomUUID(), name, ledgerAccountId, clock.instant());
            if (!merchants.insert(merchant)) {
                throw PaymentException.merchantExists(ledgerAccountId);
            }
            IssuedKey key = issueKey(merchant.id(), "Default key");
            TeamService.IssuedInvite invite = ownerEmail == null ? null : team.invite(merchant.id(), null, ownerEmail, Role.OWNER);
            return new CreatedMerchant(merchant, key, invite);
        });
    }

    public IssuedKey createKey(Merchant merchant, String label) {
        return tx.execute(status -> issueKey(merchant.id(), label));
    }

    public List<ApiKey> keys(Merchant merchant) {
        return keys.listByMerchant(merchant.id());
    }

    /** Revoking an already revoked key is a no-op; the merchant always keeps one active key. */
    public void revokeKey(Merchant merchant, UUID keyId) {
        tx.executeWithoutResult(status -> {
            List<ApiKey> active = keys.lockActive(merchant.id());
            boolean isActive = active.stream().anyMatch(key -> key.id().equals(keyId));
            if (!isActive) {
                boolean exists = keys.listByMerchant(merchant.id()).stream().anyMatch(key -> key.id().equals(keyId));
                if (!exists) {
                    throw PaymentException.apiKeyNotFound(keyId);
                }
                return;
            }
            if (active.size() == 1) {
                throw PaymentException.lastApiKey();
            }
            keys.revoke(keyId, clock.instant());
        });
    }

    /** Creates and stores a key in the caller's transaction. */
    IssuedKey issueKey(UUID merchantId, String label) {
        String secret = ApiKeys.generate();
        var key = new ApiKey(UUID.randomUUID(), merchantId, label, ApiKeys.hint(secret), clock.instant(), null, null);
        keys.insert(key, ApiKeys.hash(secret));
        return new IssuedKey(key.id(), key.label(), key.hint(), key.createdAt(), secret);
    }
}
