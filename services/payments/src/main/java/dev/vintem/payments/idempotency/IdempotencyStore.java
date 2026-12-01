package dev.vintem.payments.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.error.PaymentException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores the outcome of every write request by merchant and {@code Idempotency-Key}. All methods run inside
 * the caller's transaction, so a claim disappears if the work it guards rolls back.
 */
// Named so it does not clash with the outbox starter's IdempotencyStore bean, which payments does not use (ADR 0015).
@Repository("paymentsIdempotencyStore")
public class IdempotencyStore {

    public sealed interface Claim {
        /** First use of the key: the caller does the work. */
        record New() implements Claim {}

        /** The key already finished: send this response again. */
        record Replay(IdempotentResponse response) implements Claim {}

        /** The key is still being processed; {@code operationId} is the money movement it waits on, if any. */
        record InProgress(UUID operationId) implements Claim {}
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public IdempotencyStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** SHA-256 of the endpoint and the JSON form of the request, used to detect a key reused for another request. */
    public String fingerprint(String endpoint, Object request) {
        try {
            byte[] canonical = (endpoint + "\n" + json.writeValueAsString(request)).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("request could not be serialized for its fingerprint", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }

    /**
     * Claims the key. A concurrent transaction holding the same key makes this wait until it ends.
     * A key reused with a different request fails with {@code idempotency-conflict}.
     */
    public Claim claim(UUID merchantId, String key, String requestHash) {
        int inserted = jdbc.sql("""
                        INSERT INTO idempotency_record (merchant_id, key, request_hash, status)
                        VALUES (:merchant, :key, :hash, 'IN_PROGRESS')
                        ON CONFLICT (merchant_id, key) DO NOTHING
                        """)
                .param("merchant", merchantId)
                .param("key", key)
                .param("hash", requestHash)
                .update();
        if (inserted == 1) {
            return new Claim.New();
        }
        record Existing(String hash, String status, UUID operationId, Integer responseStatus, String body) {}
        Existing existing = jdbc.sql("""
                        SELECT request_hash, status, operation_id, response_status, response_body::text AS body
                        FROM idempotency_record WHERE merchant_id = :merchant AND key = :key
                        """)
                .param("merchant", merchantId)
                .param("key", key)
                .query((rs, row) -> new Existing(
                        rs.getString("request_hash"),
                        rs.getString("status"),
                        rs.getObject("operation_id", UUID.class),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("body")))
                .single();
        if (!existing.hash().equals(requestHash)) {
            throw PaymentException.idempotencyConflict(key);
        }
        if (existing.status().equals("DONE")) {
            return new Claim.Replay(new IdempotentResponse(existing.responseStatus(), existing.body(), true));
        }
        return new Claim.InProgress(existing.operationId());
    }

    public void attachOperation(UUID merchantId, String key, UUID operationId) {
        jdbc.sql("UPDATE idempotency_record SET operation_id = :operationId WHERE merchant_id = :merchant AND key = :key")
                .param("merchant", merchantId)
                .param("key", key)
                .param("operationId", operationId)
                .update();
    }

    /** Records the response for {@code key} and returns it as sent the first time. */
    public IdempotentResponse complete(UUID merchantId, String key, int status, Object body) {
        String serialized = serialize(body);
        jdbc.sql("""
                        UPDATE idempotency_record SET status = 'DONE', response_status = :status,
                                                      response_body = CAST(:body AS jsonb)
                        WHERE merchant_id = :merchant AND key = :key
                        """)
                .param("merchant", merchantId)
                .param("key", key)
                .param("status", status)
                .param("body", serialized)
                .update();
        return new IdempotentResponse(status, serialized, false);
    }

    /** Records the response for whichever key waits on {@code operationId}, if any. */
    public void completeOperation(UUID operationId, int status, Object body) {
        jdbc.sql("""
                        UPDATE idempotency_record SET status = 'DONE', response_status = :status,
                                                      response_body = CAST(:body AS jsonb)
                        WHERE operation_id = :operationId
                        """)
                .param("operationId", operationId)
                .param("status", status)
                .param("body", serialize(body))
                .update();
    }

    /** Forgets the key of a request that failed on a business rule, so a retry is evaluated again. */
    public void releaseOperation(UUID operationId) {
        jdbc.sql("DELETE FROM idempotency_record WHERE operation_id = :operationId").param("operationId", operationId).update();
    }

    public Optional<IdempotentResponse> find(UUID merchantId, String key) {
        return jdbc.sql("""
                        SELECT response_status, response_body::text AS body FROM idempotency_record
                        WHERE merchant_id = :merchant AND key = :key AND status = 'DONE'
                        """)
                .param("merchant", merchantId)
                .param("key", key)
                .query((rs, row) -> new IdempotentResponse(rs.getInt("response_status"), rs.getString("body"), true))
                .optional();
    }

    private String serialize(Object body) {
        try {
            return json.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("response could not be serialized", e);
        }
    }
}
