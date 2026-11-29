package dev.vintem.payments.risk;

import dev.vintem.payments.PaymentsTestBase;
import org.springframework.test.context.TestPropertySource;

/** PaymentsTestBase relaxes the velocity rules so unrelated tests can reuse sandbox cards; risk tests restore them. */
@TestPropertySource(properties = {"vintem.payments.risk.velocity-max=5", "vintem.payments.risk.declines-max=3"})
abstract class RiskTestBase extends PaymentsTestBase {}
