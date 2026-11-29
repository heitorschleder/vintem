package dev.vintem.payments.risk;

import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class HighAmountRule implements RiskRule {

    private final RiskProperties properties;

    HighAmountRule(RiskProperties properties) {
        this.properties = properties;
    }

    @Override
    public Optional<RiskSignal> evaluate(RiskContext context) {
        if (context.amountMinor() < properties.highAmountMinor()) {
            return Optional.empty();
        }
        return Optional.of(new RiskSignal("high_amount", properties.highAmountScore(),
                "amount is at or above " + properties.highAmountMinor() + " minor units"));
    }
}
