package dev.vintem.payments.merchant;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class MerchantRepository {

    private final JdbcClient jdbc;

    public MerchantRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** False when another merchant already owns the ledger account. */
    boolean insert(Merchant merchant) {
        return jdbc.sql("""
                        INSERT INTO merchant (id, name, ledger_account_id, created_at)
                        VALUES (:id, :name, :account, :createdAt)
                        ON CONFLICT (ledger_account_id) DO NOTHING
                        """)
                .param("id", merchant.id())
                .param("name", merchant.name())
                .param("account", merchant.ledgerAccountId())
                .param("createdAt", Timestamp.from(merchant.createdAt()))
                .update() == 1;
    }

    public Optional<Merchant> findById(UUID id) {
        return jdbc.sql("SELECT * FROM merchant WHERE id = :id").param("id", id).query(MerchantRepository::map).optional();
    }

    /** The merchant owning an active (not revoked) key with this hash. */
    public Optional<Merchant> findByApiKeyHash(String secretHash) {
        return jdbc.sql("""
                        SELECT m.* FROM merchant m JOIN api_key k ON k.merchant_id = m.id
                        WHERE k.secret_hash = :hash AND k.revoked_at IS NULL
                        """)
                .param("hash", secretHash)
                .query(MerchantRepository::map)
                .optional();
    }

    static Merchant map(ResultSet rs, int row) throws SQLException {
        return new Merchant(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getObject("ledger_account_id", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }
}
