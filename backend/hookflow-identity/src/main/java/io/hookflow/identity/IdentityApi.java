package io.hookflow.identity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class IdentityApi {
    record Registration(@NotBlank @Size(max=120) String tenantName,
            @NotBlank @Email @Size(max=254) String email, @NotBlank @Size(min=12,max=128) String password) { }
    record Login(@NotNull UUID tenantId, @NotBlank @Email @Size(max=254) String email,
            @NotBlank @Size(max=128) String password) { }
    record Session(String accessToken, UUID tenantId, UUID userId) { }
    record NewKey(@NotBlank @Size(max=120) String name, @NotNull @Future Instant expiresAt) { }
    record Member(@NotNull UUID userId, @NotNull MembershipRole role) { }
    record TenantStatus(@NotNull Boolean active) { }

    private final Accounts accounts;
    private final Sessions sessions;
    private final ApiKeys keys;
    IdentityApi(Accounts accounts, Sessions sessions, ApiKeys keys) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.keys = keys;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    Session register(@Valid @RequestBody Registration body) {
        return session(accounts.register(body.tenantName(), body.email(), body.password()));
    }

    @PostMapping("/auth/login")
    Session login(@Valid @RequestBody Login body) {
        return session(accounts.login(body.tenantId(), body.email(), body.password()));
    }

    private Session session(TenantPrincipal principal) {
        return new Session(sessions.issue(principal), principal.tenantId(), principal.subjectId());
    }

    @GetMapping("/identity")
    TenantPrincipal identity(@AuthenticationPrincipal TenantPrincipal actor) { return actor; }

    @PostMapping("/members")
    @ResponseStatus(HttpStatus.CREATED)
    void addMember(@AuthenticationPrincipal TenantPrincipal actor, @Valid @RequestBody Member body) {
        accounts.addMember(actor.tenantId(), body.userId(), body.role());
    }

    @PutMapping("/platform/tenants/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void tenantStatus(@PathVariable UUID id, @Valid @RequestBody TenantStatus body) {
        accounts.setTenantActive(id, body.active());
    }

    @PostMapping("/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    ApiKeys.Issued create(@AuthenticationPrincipal TenantPrincipal actor, @Valid @RequestBody NewKey body) {
        return keys.create(actor.tenantId(), body.name(), body.expiresAt());
    }

    @GetMapping("/api-keys")
    List<ApiKeys.Metadata> list(@AuthenticationPrincipal TenantPrincipal actor) { return keys.list(actor.tenantId()); }

    @PostMapping("/api-keys/{id}/rotate")
    ApiKeys.Issued rotate(@AuthenticationPrincipal TenantPrincipal actor, @PathVariable UUID id) {
        return keys.rotate(actor.tenantId(), id);
    }

    @DeleteMapping("/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal TenantPrincipal actor, @PathVariable UUID id) {
        keys.revoke(actor.tenantId(), id);
    }
}
