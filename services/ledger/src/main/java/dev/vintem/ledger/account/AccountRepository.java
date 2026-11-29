package dev.vintem.ledger.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private static final String COLUMNS =
            "id, code, name, type, currency, allow_negative, balance_minor, created_at";

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts the account, or returns empty when the code is already taken. */
    public Optional<Account> insert(UUID id, CreateAccountRequest request) {
        return jdbc.sql("""
                        INSERT INTO account (id, code, name, type, currency, allow_negative)
                        VALUES (:id, :code, :name, :type, :currency, :allowNegative)
                        ON CONFLICT (code) DO NOTHING
                        RETURNING %s
                        """.formatted(COLUMNS))
                .param("id", id)
                .param("code", request.code())
                .param("name", request.name())
                .param("type", request.type().name())
                .param("currency", request.currency())
                .param("allowNegative", Boolean.TRUE.equals(request.allowNegative()))
                .query(AccountRepository::map)
                .optional();
    }

    public Optional<Account> findById(UUID id) {
        return jdbc.sql("SELECT %s FROM account WHERE id = :id".formatted(COLUMNS))
                .param("id", id)
                .query(AccountRepository::map)
                .optional();
    }

    /**
     * Locks the given accounts until the transaction ends. Rows are locked in id order so two
     * entries touching the same accounts in opposite directions cannot deadlock.
     */
    public Map<UUID, Account> lockAll(Collection<UUID> ids) {
        var accounts = new LinkedHashMap<UUID, Account>();
        jdbc.sql("SELECT %s FROM account WHERE id = ANY(:ids) ORDER BY id FOR UPDATE".formatted(COLUMNS))
                .param("ids", ids.toArray(UUID[]::new))
                .query(AccountRepository::map)
                .list()
                .forEach(account -> accounts.put(account.id(), account));
        return accounts;
    }

    public void updateBalance(UUID id, long balanceMinor) {
        jdbc.sql("UPDATE account SET balance_minor = :balance WHERE id = :id")
                .param("balance", balanceMinor)
                .param("id", id)
                .update();
    }

    private static Account map(ResultSet rs, int row) throws SQLException {
        return new Account(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                AccountType.valueOf(rs.getString("type")),
                rs.getString("currency"),
                rs.getBoolean("allow_negative"),
                rs.getLong("balance_minor"),
                rs.getTimestamp("created_at").toInstant());
    }
}
