package dev.vintem.wallet.holder;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class HolderRepository {

    /** A holder with the fields sign-in needs. */
    public record Credentials(Holder holder, String passwordHash, int failedSignIns, Instant lockedUntil) {}

    /** A Pix key with the holder it belongs to. */
    public record KeyOwner(String key, String type, Holder holder) {}

    private static final String COLUMNS = "id, name, document, ledger_account_id";

    private final JdbcClient jdbc;

    public HolderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Holder> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM holder WHERE id = :id")
                .param("id", id)
                .query(HolderRepository::holder)
                .optional();
    }

    /** Locks the row, so concurrent sign-ins for one holder count failures one at a time. */
    public Optional<Credentials> lockByDocument(String document) {
        return jdbc.sql("SELECT " + COLUMNS + ", password_hash, failed_sign_ins, locked_until FROM holder WHERE document = :document FOR UPDATE")
                .param("document", document)
                .query((rs, row) -> {
                    Timestamp locked = rs.getTimestamp("locked_until");
                    return new Credentials(holder(rs, row), rs.getString("password_hash"), rs.getInt("failed_sign_ins"),
                            locked == null ? null : locked.toInstant());
                })
                .optional();
    }

    public void recordSignInAttempt(UUID id, int failedSignIns, Instant lockedUntil) {
        jdbc.sql("UPDATE holder SET failed_sign_ins = :failed, locked_until = :locked WHERE id = :id")
                .param("id", id)
                .param("failed", failedSignIns)
                .param("locked", lockedUntil == null ? null : Timestamp.from(lockedUntil))
                .update();
    }

    /** The holder of a Pix key, matched exactly; callers normalize the key with {@link PixKey#normalize}. */
    public Optional<KeyOwner> findByKey(String key) {
        return jdbc.sql("""
                        SELECT k.key, k.type, h.id, h.name, h.document, h.ledger_account_id
                        FROM pix_key k JOIN holder h ON h.id = k.holder_id
                        WHERE k.key = :key
                        """)
                .param("key", key)
                .query((rs, row) -> new KeyOwner(rs.getString("key"), rs.getString("type"), holder(rs, row)))
                .optional();
    }

    /** Keys ordered by type (CPF, EMAIL, PHONE, RANDOM), then value. */
    public List<PixKey> keysOf(UUID holderId) {
        return jdbc.sql("SELECT key, type, holder_id FROM pix_key WHERE holder_id = :holder ORDER BY type, key")
                .param("holder", holderId)
                .query((rs, row) -> new PixKey(rs.getString("key"), rs.getString("type"), rs.getObject("holder_id", UUID.class)))
                .list();
    }

    static Holder holder(ResultSet rs, int row) throws SQLException {
        return new Holder(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("document").trim(),
                rs.getObject("ledger_account_id", UUID.class));
    }
}
