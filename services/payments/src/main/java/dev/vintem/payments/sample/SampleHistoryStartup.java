package dev.vintem.payments.sample;

import dev.vintem.payments.merchant.MerchantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Compose's seed: fills the sample merchant's history when the service starts, before it reports ready. A merchant
 * that has one (or already has payments) is left alone, so a restart changes nothing. A failure is logged, not
 * fatal: the sandbox still works, and ./demo seed or a restart tries again.
 */
@Component
@ConditionalOnProperty("vintem.payments.sample-history.enabled")
public class SampleHistoryStartup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SampleHistoryStartup.class);

    private final SampleHistoryService service;
    private final MerchantRepository merchants;
    private final SampleHistoryProperties properties;

    public SampleHistoryStartup(SampleHistoryService service, MerchantRepository merchants, SampleHistoryProperties properties) {
        this.service = service;
        this.merchants = merchants;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (properties.startupMerchant() == null) {
            return;
        }
        var merchant = merchants.findById(properties.startupMerchant());
        if (merchant.isEmpty()) {
            log.warn("sample history: merchant {} does not exist; nothing generated", properties.startupMerchant());
            return;
        }
        try {
            var result = service.create(merchant.get(), properties.seed(), null);
            var h = result.history();
            log.info("sample history for {}: {} days ({} to {}), {} payments, seed {}{}", merchant.get().name(), h.days(),
                    h.firstDay(), h.lastDay(), h.payments(), h.seed(),
                    result.created() ? " (reproduce with VINTEM_SAMPLE_HISTORY_SEED=" + h.seed() + ")" : ", already written");
        } catch (RuntimeException e) {
            log.warn("sample history for {} not generated: {}", merchant.get().name(), e.getMessage());
        }
    }
}
