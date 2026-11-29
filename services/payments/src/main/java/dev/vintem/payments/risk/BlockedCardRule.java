package dev.vintem.payments.risk;

import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class BlockedCardRule implements RiskRule {

    private final BlockedCardRepository blocked;
    private final RiskProperties properties;

    BlockedCardRule(BlockedCardRepository blocked, RiskProperties properties) {
        this.blocked = blocked;
        this.properties = properties;
    }

    @Override
    public Optional<RiskSignal> evaluate(RiskContext context) {
        if (!blocked.isBlocked(context.merchantId(), context.cardFingerprint())) {
            return Optional.empty();
        }
        return Optional.of(new RiskSignal("blocked_card", properties.blockedCardScore(), "the merchant blocked this card"));
    }
}
