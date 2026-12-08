package dev.vintem.payments;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Dashboard users for tests: inserted straight into the database, signed in through the API. */
public final class TestUsers {

    public static final String PASSWORD = "correct horse battery";
    private static final BCryptPasswordEncoder BCRYPT = new BCryptPasswordEncoder(4);

    private TestUsers() {}

    public static String email() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    public static UUID insert(JdbcClient jdbc, UUID merchantId, String email, String role) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO merchant_user (id, merchant_id, email, name, role, password_hash, created_at)
                        VALUES (:id, :merchant, :email, 'Test user', :role, :hash, :now)
                        """)
                .param("id", id).param("merchant", merchantId).param("email", email).param("role", role)
                .param("hash", BCRYPT.encode(PASSWORD)).param("now", Timestamp.from(Instant.now()))
                .update();
        return id;
    }

    public static ResponseEntity<JsonNode> signIn(TestRestTemplate http, String email, String password) {
        return http.postForEntity("/sessions", Map.of("email", email, "password", password), JsonNode.class);
    }

    /** A signed-in session token for a new user of {@code merchantId} with {@code role}. */
    public static String session(TestRestTemplate http, JdbcClient jdbc, UUID merchantId, String role) {
        String email = email();
        insert(jdbc, merchantId, email, role);
        ResponseEntity<JsonNode> response = signIn(http, email, PASSWORD);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("sign-in failed: " + response);
        }
        return response.getBody().get("token").asText();
    }
}
