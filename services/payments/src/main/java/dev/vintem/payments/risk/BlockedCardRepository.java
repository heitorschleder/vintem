package dev.vintem.payments.risk;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BlockedCardRepository {

    private final JdbcClient jdbc;

    public BlockedCardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    boolean isBlocked(UUID merchantId, String fingerprint) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM blocked_card WHERE merchant_id = :merchant AND card_fingerprint = :fp)")
                .param("merchant", merchantId)
                .param("fp", fingerprint)
                .query(Boolean.class)
                .single();
    }
}
