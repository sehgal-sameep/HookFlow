package io.hookflow.identity;

import java.util.UUID;

/** Identity resolved from a live membership or integration credential. */
public record TenantPrincipal(UUID tenantId, UUID subjectId, String role, boolean platformAdmin) { }
