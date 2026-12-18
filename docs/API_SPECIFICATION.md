# Operational HTTP API

`GET /actuator/health/liveness` reports application liveness. `GET /actuator/health/readiness` checks application readiness, PostgreSQL, Kafka broker metadata and Valkey. Healthy probes return HTTP 200 and a JSON status of UP. A down dependency yields HTTP 503 on readiness. The local Compose deployment exposes these endpoints on loopback.

## Identity API

All paths below start with `/api/v1`. Send JSON request bodies and use `Authorization: Bearer <credential>` on protected requests. The API accepts a user JWT or a generated API key as indicated below. The caller's tenant comes from the authenticated principal. HTTPS is required when exposing credentials beyond local development.

| Method and path | Access | Request and result |
| --- | --- | --- |
| POST /auth/register | Public | Send tenantName, email, password (12–128 characters). Creates a new tenant and its first administrator. Returns 201 with accessToken, tenantId and userId. Duplicate email returns 409. |
| POST /auth/login | Public | Send tenantId, email and password. Returns 200 with the same session fields. Invalid credentials or membership return 401. |
| GET /identity | User or integration | Returns tenantId, subjectId, role and platformAdmin. For integrations, subjectId is the stable credential ID. |
| POST /members | Tenant admin | Send an existing userId and role (DEVELOPER or TENANT_ADMIN). Grants membership in the caller's tenant. Returns 201, or 409 for an existing membership. |
| POST /api-keys | Tenant admin | Send name and expiresAt as a future ISO-8601 instant. Returns 201 with id and apiKey. |
| GET /api-keys | Tenant admin | Returns metadata for up to 100 newest credentials in the current tenant. |
| POST /api-keys/{id}/rotate | Tenant admin | Returns id and a replacement apiKey. The old secret stops working immediately. Revoked or expired keys cannot rotate. |
| DELETE /api-keys/{id} | Tenant admin | Revokes the credential. Returns 204, including repeat revocation by the owner. |
| PUT /platform/tenants/{id}/status | Platform admin | Send a boolean active field. Returns 204. Suspended tenants cannot authenticate. |

For example, a registration body is `{"tenantName":"Example","email":"admin@example.test","password":"<your-generated-password>"}`. Save the returned tenantId for login. Treat accessToken and apiKey as secrets. Log in again when the 15-minute session expires. Missing or invalid credentials yield 401 on protected identity routes, insufficient privilege yields 403, and another tenant's key ID yields 404 on mutation.

To grant the initial platform operator, the database operator verifies a registered user's identity and sets hookflow.users.platform_admin to true for that user's UUID. A platform operator needs an active home membership to authenticate. Keep that home tenant active while administering other tenants.
