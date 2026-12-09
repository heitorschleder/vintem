package dev.vintem.payments.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    public record Credentials(MerchantUser user, String passwordHash) {}

    private static final String COLUMNS = "id, merchant_id, email, name, role, created_at";

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false when a user already has the e-mail address */
    public boolean insert(MerchantUser user, String passwordHash) {
        return jdbc.sql("""
                        INSERT INTO merchant_user (id, merchant_id, email, name, role, password_hash, created_at)
                        VALUES (:id, :merchant, :email, :name, :role, :hash, :createdAt)
                        ON CONFLICT (email) DO NOTHING
                        """)
                .param("id", user.id())
                .param("merchant", user.merchantId())
                .param("email", user.email())
                .param("name", user.name())
                .param("role", user.role().name())
                .param("hash", passwordHash)
                .param("createdAt", Timestamp.from(user.createdAt()))
                .update() == 1;
    }

    public boolean emailExists(String email) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM merchant_user WHERE email = :email)")
                .param("email", email)
                .query(Boolean.class)
                .single();
    }

    public Optional<Credentials> credentialsByEmail(String email) {
        return jdbc.sql("SELECT " + COLUMNS + ", password_hash FROM merchant_user WHERE email = :email")
                .param("email", email)
                .query((rs, row) -> new Credentials(map(rs), rs.getString("password_hash")))
                .optional();
    }

    public Optional<MerchantUser> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM merchant_user WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> map(rs))
                .optional();
    }

    public List<MerchantUser> listByMerchant(UUID merchantId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM merchant_user WHERE merchant_id = :merchant ORDER BY created_at, email")
                .param("merchant", merchantId)
                .query((rs, row) -> map(rs))
                .list();
    }

    /** The merchant's users, locked until the transaction ends, so two removals cannot both pass the last-owner check. */
    public List<MerchantUser> lockByMerchant(UUID merchantId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM merchant_user WHERE merchant_id = :merchant ORDER BY id FOR UPDATE")
                .param("merchant", merchantId)
                .query((rs, row) -> map(rs))
                .list();
    }

    public void delete(UUID id) {
        jdbc.sql("DELETE FROM merchant_user WHERE id = :id").param("id", id).update();
    }

    static MerchantUser map(ResultSet rs) throws SQLException {
        return new MerchantUser(rs.getObject("id", UUID.class), rs.getObject("merchant_id", UUID.class),
                rs.getString("email"), rs.getString("name"), Role.valueOf(rs.getString("role")),
                rs.getTimestamp("created_at").toInstant());
    }
}
