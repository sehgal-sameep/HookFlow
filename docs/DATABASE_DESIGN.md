# Database foundation

Flyway records migration history in public.flyway_schema_history. V1 creates the hookflow schema for application tables. Future migrations should qualify their table names and run through Flyway.

## Phase 2 identity tables

Migration V2 adds hookflow.tenants, users, memberships and api_keys. Users have a globally unique normalized email, a password hash, an active flag and a separate platform administrator grant. Memberships reference both parents and enforce one role per (tenant_id, user_id). The owner of an integration credential is fixed at creation. Its unique binary digest supports indexed authentication, and a tenant/time index supports management queries. Expiry and revocation are evaluated using PostgreSQL time.

Credential material and JWTs are excluded from management list responses. JWTs are issued without a server-side session table. A request resolves the current membership or integration key before entering application services.
