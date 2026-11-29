package dev.vintem.payments.risk;

import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class CardVelocityRule implements RiskRule {

    private final CardHistory history;
    private final RiskProperties properties;

    CardVelocityRule(CardHistory history, RiskProperties properties) {
        this.history = history;
        this.properties = properties;
    }

    @Override
    public Optional<RiskSignal> evaluate(RiskContext context) {
        int attempts = history.attemptsSince(context.cardFingerprint(), context.now().minus(properties.velocityWindow()));
        if (attempts < properties.velocityMax()) {
            return Optional.empty();
        }
        return Optional.of(new RiskSignal("card_velocity", properties.velocityScore(),
                "card used " + attempts + " times in the last " + properties.velocityWindow().toMinutes() + " minutes"));
    }
}
