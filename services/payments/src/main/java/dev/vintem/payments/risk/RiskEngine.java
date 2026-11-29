package dev.vintem.payments.risk;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Runs every rule and adds up the points of those that fire. */
@Component
public class RiskEngine {

    private final List<RiskRule> rules;

    public RiskEngine(List<RiskRule> rules) {
        this.rules = rules;
    }

    public RiskAssessment assess(RiskContext context) {
        List<RiskSignal> signals = rules.stream()
                .map(rule -> rule.evaluate(context))
                .flatMap(Optional::stream)
                .toList();
        return new RiskAssessment(signals.stream().mapToInt(RiskSignal::score).sum(), signals);
    }
}
