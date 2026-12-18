package io.hookflow.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class ApiKeys {
    private final JdbcClient db;
    private final SecureRandom random = new SecureRandom();

    ApiKeys(JdbcClient db) { this.db = db; }

    record Issued(UUID id, String apiKey) { }
    record Metadata(UUID id, String name, Instant expiresAt, boolean revoked) { }

    Issued create(UUID tenant, String name, Instant expiry) {
        UUID id = UUID.randomUUID();
        String token = generate();
        db.sql("INSERT INTO hookflow.api_keys(id,tenant_id,name,digest,expires_at) VALUES (?,?,?,?,?)")
                .params(id, tenant, name.strip(), digest(token), java.sql.Timestamp.from(expiry)).update();
        return new Issued(id, token);
    }

    List<Metadata> list(UUID tenant) {
        return db.sql("""
                SELECT id,name,expires_at,revoked_at FROM hookflow.api_keys
                WHERE tenant_id=? ORDER BY created_at DESC LIMIT 100
                """).param(tenant).query((rs, i) -> new Metadata(rs.getObject("id", UUID.class),
                        rs.getString("name"), rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("revoked_at") != null)).list();
    }

    Issued rotate(UUID tenant, UUID id) {
        String token = generate();
        requireRow(db.sql("""
                UPDATE hookflow.api_keys SET digest=? WHERE tenant_id=? AND id=?
                AND revoked_at IS NULL AND expires_at > now()
                """).params(digest(token), tenant, id).update());
        return new Issued(id, token);
    }

    void revoke(UUID tenant, UUID id) {
        requireRow(db.sql("UPDATE hookflow.api_keys SET revoked_at=COALESCE(revoked_at,now()) WHERE tenant_id=? AND id=?")
                .params(tenant, id).update());
    }

    Optional<TenantPrincipal> resolve(String token) {
        if (token.length() != 46) return Optional.empty();
        return db.sql("""
                SELECT k.tenant_id,k.id FROM hookflow.api_keys k JOIN hookflow.tenants t ON t.id=k.tenant_id
                WHERE k.digest=? AND k.revoked_at IS NULL AND k.expires_at > now() AND t.active
                """).param(digest(token)).query((rs, i) -> new TenantPrincipal(rs.getObject("tenant_id", UUID.class),
                        rs.getObject("id", UUID.class), "INTEGRATION", false)).optional();
    }

    private String generate() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return "hf_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static void requireRow(int changed) {
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
