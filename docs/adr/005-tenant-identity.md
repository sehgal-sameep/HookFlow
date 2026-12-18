# ADR-005 · Tenant identity and authorization

Accepted in Phase 2. HookFlow uses a shared PostgreSQL schema. Each authenticated request carries a TenantPrincipal containing a trusted tenant ID, subject ID and current role. Tenant-owned operations take the tenant ID from that principal. Credential mutations match both tenant and credential IDs in SQL. A platform status change requires a separately granted platform privilege.

User registration creates a new tenant, user and initial administrator membership in one transaction. An existing account joins another tenant through an explicit membership grant. The login request names the desired tenant and must prove both the user's password and an active membership.

User sessions use HS256 with a dedicated operator-provided signing key, a fixed issuer and audience, and a 15-minute lifetime. Spring Security validates the bearer token; a database lookup confirms current user, membership and tenant state on every authenticated request. This costs a database read and allows committed membership changes to affect the next request. Short-lived, claim-only authorization would delay revocation. Replacing the signing key invalidates all existing JWTs. Instances serving the same installation must share the signing key.

Integration credentials use 32 random bytes, carry a distinct prefix, and persist only a SHA-256 digest. The stable credential UUID identifies the producer across rotation. Key issuance and rotation return the secret once. Rotation replaces the digest atomically and preserves expiry. Passwords use salted PBKDF2-HMAC-SHA256 at 600,000 iterations. Tenant suspension blocks both credential types.

Self-registration is enabled. Platform operator privileges require an explicit database grant. Login throttling, verified email invitations and administrative audit history remain follow-up work before an internet-facing deployment.
