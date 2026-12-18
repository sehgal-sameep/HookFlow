package io.hookflow.identity;

import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Accounts {
    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    Accounts(JdbcClient db, PasswordEncoder passwords) {
        this.db = db;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public TenantPrincipal register(String tenant, String email, String password) {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        try {
            db.sql("INSERT INTO hookflow.users(id,email,password_hash) VALUES (?,?,?)")
                    .params(userId, email.toLowerCase(Locale.ROOT), passwords.encode(password)).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Account already registered");
        }
        db.sql("INSERT INTO hookflow.tenants(id,name) VALUES (?,?)").params(tenantId, tenant.strip()).update();
        addMember(tenantId, userId, MembershipRole.TENANT_ADMIN);
        return new TenantPrincipal(tenantId, userId, "TENANT_ADMIN", false);
    }

    TenantPrincipal login(UUID tenantId, String email, String password) {
        var user = db.sql("SELECT id,password_hash FROM hookflow.users WHERE email=? AND active")
                .param(email.toLowerCase(Locale.ROOT)).query((rs, i) ->
                        new Login(rs.getObject("id", UUID.class), rs.getString("password_hash"))).optional();
        boolean matches = passwords.matches(password, user.map(Login::hash).orElse(dummyHash));
        if (!matches || user.isEmpty()) throw denied();
        return membership(tenantId, user.get().id()).orElseThrow(Accounts::denied);
    }

    java.util.Optional<TenantPrincipal> membership(UUID tenantId, UUID userId) {
        return db.sql("""
                SELECT m.role,u.platform_admin FROM hookflow.memberships m
                JOIN hookflow.users u ON u.id=m.user_id
                JOIN hookflow.tenants t ON t.id=m.tenant_id
                WHERE m.tenant_id=? AND m.user_id=? AND u.active AND t.active
                """).params(tenantId, userId).query((rs, i) -> new TenantPrincipal(tenantId, userId,
                        rs.getString("role"), rs.getBoolean("platform_admin"))).optional();
    }

    void addMember(UUID tenantId, UUID userId, MembershipRole role) {
        try {
            int added = db.sql("""
                    INSERT INTO hookflow.memberships(tenant_id,user_id,role)
                    SELECT ?,id,? FROM hookflow.users WHERE id=? AND active
                    """).params(tenantId, role.name(), userId).update();
            if (added == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    void setTenantActive(UUID tenantId, boolean active) {
        if (db.sql("UPDATE hookflow.tenants SET active=? WHERE id=?").params(active, tenantId).update() == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }

    private record Login(UUID id, String hash) { }
}
