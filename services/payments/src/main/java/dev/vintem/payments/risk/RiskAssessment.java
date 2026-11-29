package dev.vintem.payments.risk;

import java.util.List;

public record RiskAssessment(int score, List<RiskSignal> signals) {

    public boolean declined(int threshold) {
        return score >= threshold;
    }
}
