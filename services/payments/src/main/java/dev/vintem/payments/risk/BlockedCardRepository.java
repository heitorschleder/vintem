package dev.vintem.payments.risk;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BlockedCardRepository {

    private final JdbcClient jdbc;

    public BlockedCardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record BlockedCard(UUID id, String cardLast4, String reason, Instant createdAt) {}

    /** Blocks the card; when it is already blocked, returns the existing entry and {@code created = false}. */
    record BlockResult(BlockedCard card, boolean created) {}

    BlockResult block(UUID merchantId, String fingerprint, String last4, String reason, Instant now) {
        var inserted = jdbc.sql("""
                        INSERT INTO blocked_card (id, merchant_id, card_fingerprint, card_last4, reason, created_at)
                        VALUES (:id, :merchant, :fp, :last4, :reason, :now)
                        ON CONFLICT (merchant_id, card_fingerprint) DO NOTHING
                        RETURNING id, card_last4, reason, created_at
                        """)
                .param("id", UUID.randomUUID())
                .param("merchant", merchantId)
                .param("fp", fingerprint)
                .param("last4", last4)
                .param("reason", reason)
                .param("now", Timestamp.from(now))
                .query(BlockedCardRepository::map)
                .optional();
        if (inserted.isPresent()) {
            return new BlockResult(inserted.get(), true);
        }
        BlockedCard existing = jdbc.sql("""
                        SELECT id, card_last4, reason, created_at FROM blocked_card
                        WHERE merchant_id = :merchant AND card_fingerprint = :fp
                        """)
                .param("merchant", merchantId)
                .param("fp", fingerprint)
                .query(BlockedCardRepository::map)
                .single();
        return new BlockResult(existing, false);
    }

    List<BlockedCard> list(UUID merchantId) {
        return jdbc.sql("""
                        SELECT id, card_last4, reason, created_at FROM blocked_card
                        WHERE merchant_id = :merchant ORDER BY created_at DESC, id DESC
                        """)
                .param("merchant", merchantId)
                .query(BlockedCardRepository::map)
                .list();
    }

    boolean delete(UUID merchantId, UUID id) {
        return jdbc.sql("DELETE FROM blocked_card WHERE id = :id AND merchant_id = :merchant")
                .param("id", id)
                .param("merchant", merchantId)
                .update() == 1;
    }

    private static BlockedCard map(ResultSet rs, int row) throws SQLException {
        return new BlockedCard(rs.getObject("id", UUID.class), rs.getString("card_last4"), rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant());
    }

    boolean isBlocked(UUID merchantId, String fingerprint) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM blocked_card WHERE merchant_id = :merchant AND card_fingerprint = :fp)")
                .param("merchant", merchantId)
                .param("fp", fingerprint)
                .query(Boolean.class)
                .single();
    }
}
