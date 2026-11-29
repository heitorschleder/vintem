package dev.vintem.payments.risk;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RiskEngineTest {

    static final RiskContext CONTEXT = new RiskContext(UUID.randomUUID(), 1000, "fp", Instant.now());

    static RiskRule firing(String name, int score) {
        return context -> Optional.of(new RiskSignal(name, score, name + " fired"));
    }

    static final RiskRule SILENT = context -> Optional.empty();

    @Test
    void scoreIsTheSumOfTheSignalsThatFired() {
        var engine = new RiskEngine(List.of(firing("a", 40), SILENT, firing("b", 59)));

        RiskAssessment assessment = engine.assess(CONTEXT);

        assertThat(assessment.score()).isEqualTo(99);
        assertThat(assessment.signals()).extracting(RiskSignal::rule).containsExactly("a", "b");
        assertThat(assessment.declined(100)).isFalse();
    }

    @Test
    void aScoreAtTheThresholdDeclines() {
        var engine = new RiskEngine(List.of(firing("a", 40), firing("b", 60)));

        assertThat(engine.assess(CONTEXT).declined(100)).isTrue();
    }

    @Test
    void noSignalsMeansZero() {
        assertThat(new RiskEngine(List.of(SILENT)).assess(CONTEXT).score()).isZero();
    }
}
