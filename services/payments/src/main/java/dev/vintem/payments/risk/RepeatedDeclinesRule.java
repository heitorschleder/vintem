package dev.vintem.payments.risk;

import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class RepeatedDeclinesRule implements RiskRule {

    private final CardHistory history;
    private final RiskProperties properties;

    RepeatedDeclinesRule(CardHistory history, RiskProperties properties) {
        this.history = history;
        this.properties = properties;
    }

    @Override
    public Optional<RiskSignal> evaluate(RiskContext context) {
        int declines = history.processorDeclinesSince(context.cardFingerprint(),
                context.now().minus(properties.declinesWindow()));
        if (declines < properties.declinesMax()) {
            return Optional.empty();
        }
        return Optional.of(new RiskSignal("repeated_declines", properties.declinesScore(),
                "card declined " + declines + " times in the last " + properties.declinesWindow().toMinutes() + " minutes"));
    }
}
