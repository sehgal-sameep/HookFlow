# HookFlow — Architecture Blueprint

**Document Type:** Technical Architecture Specification  
**Version:** 1.0  
**Status:** Proposed Architecture  
**Primary Runtime:** Java 25  
**Framework:** Spring Boot 4.x

---

# 1. Architecture Overview

HookFlow follows an event-driven, multi-tenant architecture.

It separates:

1. Event ingestion.
2. Event normalization.
3. Event distribution.
4. Subscription resolution.
5. Delivery execution.
6. Retry and failure management.
7. Configuration management.
8. Customer-facing management APIs.

The platform accepts events from REST APIs and external Kafka clusters and routes them through a unified internal event-processing pipeline.

The architecture should support independent scaling of components while avoiding premature microservice decomposition.

# 2. High-Level Architecture

```text
                 EXTERNAL APPLICATIONS
                          |
             +------------+------------+
             |                         |
             v                         v
       REST INGESTION           KAFKA INGESTION
             |                         |
             |                         |
             +------------+------------+
                          |
                          v
                EVENT NORMALIZATION
                          |
                          v
                  EVENT PERSISTENCE
                          |
                          v
                 TRANSACTIONAL OUTBOX
                          |
                          v
                   OUTBOX PUBLISHER
                          |
                          v
                  INTERNAL KAFKA
                          |
                          v
                SUBSCRIPTION RESOLVER
                          |
                          v
                DELIVERY PERSISTENCE
                          |
                          v
                 DELIVERY OUTBOX
                          |
                          v
                  DELIVERY TOPIC
                          |
                          v
                  DELIVERY WORKERS
                          |
                +---------+---------+
                |                   |
                v                   v
          SUCCESSFUL             FAILED
           DELIVERY             DELIVERY
                |                   |
                v                   v
          PostgreSQL           RETRY SCHEDULER
                                    |
                           +--------+--------+
                           |                 |
                           v                 v
                        RETRY              DLQ
                           |
                           v
                    DELIVERY WORKERS
```

Shared infrastructure:

- PostgreSQL: durable application state.
- Kafka: event and delivery distribution.
- Valkey: caching and rate limiting.
- Prometheus: metrics collection.
- Grafana: monitoring dashboards.

# 3. Logical Components and Responsibilities

## 3.1 REST Ingestion Adapter

Responsibilities:

- Accept HTTP event requests.
- Authenticate API credentials.
- Resolve tenant identity.
- Validate event schema and size.
- Validate idempotency key.
- Normalize the event.
- Persist event and outbox entry transactionally.
- Return an acceptance response.

The API should return after durable acceptance, not after webhook delivery.

## 3.2 External Kafka Ingestion Adapter

Responsibilities:

- Connect to customer Kafka clusters.
- Consume configured topics.
- Support customer-specific authentication.
- Map topics to HookFlow event types.
- Resolve tenant and source identity from trusted integration configuration.
- Validate message schemas.
- Normalize incoming messages.
- Persist events and outbox entries.
- Commit source offsets after durable persistence.

Important:

Do not commit a source offset before the corresponding message has been durably persisted.

For concurrent partition processing, preserve safe offset commit ordering.

Handle source redelivery through database-level idempotency.

Avoid storing external Kafka credentials in plaintext.

## 3.3 Event Normalization Module

Define a common canonical event model.

Suggested structure:

```java
public record HookFlowEvent(
    UUID eventId,
    UUID tenantId,
    String eventType,
    String source,
    EventSourceType sourceType,
    Instant occurredAt,
    JsonNode payload
) {}
```

Use appropriate enums for ingestion source and event status.

Canonical event metadata should include a stable event identifier.

Avoid coupling downstream processing to REST request objects or Kafka consumer records.

## 3.4 Event Persistence and Transactional Outbox

Use PostgreSQL for authoritative event persistence.

In one transaction:

1. Insert event.
2. Insert event outbox record.
3. Commit.

Outbox publisher:

- Polls unpublished outbox records.
- Claims records safely.
- Publishes to internal Kafka.
- Marks records as published after broker acknowledgement.

Account for duplicate publication when the application crashes after Kafka acknowledgement but before marking the outbox record as published.

Downstream processing must therefore be idempotent.

Use appropriate locking, claim leases or `FOR UPDATE SKIP LOCKED` to support multiple publishers.

Avoid holding database transactions open while waiting for long network operations.

## 3.5 Internal Event Pipeline

Initial topics:

| Topic | Purpose |
|---|---|
| hookflow.events | Normalized accepted events |
| hookflow.deliveries | Delivery jobs |
| hookflow.config-events | Configuration changes |
| hookflow.dlq | Failed processing records |

Use tenant-aware partitioning.

Where ordering is required, evaluate partition keys based on aggregate/entity identity.

Do not assume Kafka ordering guarantees end-to-end HTTP delivery ordering.

Use consumer groups for parallel processing.

Define retention, replication and partition settings appropriate to the deployment environment.

## 3.6 Subscription Resolver

Consumes normalized events.

Responsibilities:

1. Identify tenant.
2. Find active subscriptions.
3. Identify matching endpoints.
4. Resolve effective delivery policies.
5. Create independent delivery records.
6. Create delivery outbox records.

One event can create multiple delivery jobs.

One delivery corresponds to one endpoint and one event.

Enforce a unique constraint on event ID and endpoint ID to prevent duplicate logical deliveries.

Use paginated or batched processing for events with large subscription fan-out.

## 3.7 Delivery Outbox

Delivery records and delivery outbox records must be created in the same PostgreSQL transaction.

A separate publisher sends delivery jobs to Kafka.

This avoids the failure scenario where delivery records exist but no worker ever receives the corresponding job.

## 3.8 Delivery Workers

Responsibilities:

- Consume delivery jobs.
- Verify current delivery eligibility.
- Acquire a delivery lease.
- Resolve or load effective configuration.
- Enforce rate and concurrency limits.
- Validate the destination URL.
- Generate HMAC signatures.
- Execute HTTP request.
- Capture response metadata.
- Update delivery state.
- Schedule retry when required.

Use bounded resource management.

Java 25 virtual threads may be evaluated for concurrent HTTP calls, but they must be combined with:

- Explicit concurrency limits.
- Connection pool management.
- Request timeouts.
- Backpressure.
- Per-tenant resource limits.

Virtual threads do not eliminate the need for resource controls.

Do not use unbounded request execution.

## 3.9 Retry Scheduler

The retry scheduler identifies deliveries whose next retry time has arrived.

Suggested retry formula:

```text
delay = min(
    initialDelay * multiplier ^ attemptNumber,
    maximumDelay
)

actualDelay = delay + randomizedJitter
```

Use a durable database-backed schedule initially.

When a delivery becomes eligible:

1. Claim the scheduled delivery.
2. Verify its status.
3. Check whether it has expired or been suspended.
4. Publish a new delivery job.
5. Update retry scheduling state safely.

Prevent concurrent schedulers from publishing the same scheduled retry unnecessarily.

Delivery leases and idempotent state transitions should protect against duplicate execution.

## 3.10 Dead Letter Queue

A delivery enters a terminal failure state after exhausting its configured retry policy or delivery lifetime.

Preserve:

- Original event reference.
- Endpoint reference.
- Attempt history.
- Final failure reason.
- Timestamp.
- Configuration version.

Allow authorized tenant users to replay eligible failed deliveries.

Replay must not mutate the original event payload.

A replay should be auditable and must have a clearly defined relationship to the original delivery.

# 4. Delivery State Machine

Suggested delivery states:

```text
PENDING
   |
   v
PROCESSING
   |
   +---------> DELIVERED
   |
   v
RETRY_SCHEDULED
   |
   v
PROCESSING
   |
   +---------> DELIVERED
   |
   +---------> FAILED
   |
   +---------> EXPIRED
```

Additional states may include:

- CANCELLED
- SUSPENDED

State transitions must be validated and persisted atomically.

Use optimistic locking or conditional updates to prevent concurrent workers from incorrectly overwriting delivery state.

Define what happens when a worker lease expires.

# 5. Configuration Architecture

Implement hierarchical delivery policies.

Priority:

```text
Event Policy
     |
Endpoint Policy
     |
Tenant Policy
     |
Platform Defaults
```

Resolve configuration field by field.

Do not replace entire policies when only one property is overridden.

Suggested model:

```java
public record DeliveryPolicy(
    HttpPolicy http,
    RetryPolicy retry,
    RateLimitPolicy rateLimit,
    ConcurrencyPolicy concurrency,
    OrderingPolicy ordering
) {}
```

Configuration must include:

### HTTP Policy

- Connection timeout.
- Response/read timeout.
- Accepted status codes.
- Redirect behavior.

### Retry Policy

- Maximum retries.
- Initial delay.
- Maximum delay.
- Backoff multiplier.
- Jitter.
- Maximum delivery age.

### Rate Limit Policy

- Requests per second.
- Burst capacity.
- Time window.

### Concurrency Policy

- Maximum endpoint concurrency.
- Maximum tenant concurrency.

Configuration lifecycle:

1. Persist configuration in PostgreSQL.
2. Increment configuration version.
3. Create audit record.
4. Publish configuration-change event.
5. Invalidate relevant cache.
6. Allow workers to resolve current operational controls.

Store the effective policy version with each delivery for auditability.

Use a hybrid snapshot/dynamic model:

- Snapshot delivery policy at creation.
- Re-evaluate emergency controls and rate limits dynamically.
- Define explicitly which policy changes affect existing deliveries.

# 6. Database Design

Suggested logical entities:

## tenants

- id
- name
- status
- created_at

## users

- id
- email
- password_hash
- status
- created_at

## tenant_memberships

- id
- tenant_id
- user_id
- role

## api_credentials

- id
- tenant_id
- key_hash
- key_prefix
- status
- expires_at

## kafka_sources

- id
- tenant_id
- source_name
- bootstrap_servers
- topic_configuration
- encrypted_credentials
- status

## events

- id
- tenant_id
- event_type
- source
- source_type
- payload
- idempotency_key
- occurred_at
- created_at

## event_outbox

- id
- event_id
- status
- published_at
- created_at

## endpoints

- id
- tenant_id
- name
- url
- encrypted_signing_secret
- status

## subscriptions

- id
- tenant_id
- endpoint_id
- event_type
- status

## deliveries

- id
- tenant_id
- event_id
- endpoint_id
- status
- attempt_count
- next_retry_at
- lease_until
- policy_version
- created_at
- updated_at

## delivery_attempts

- id
- delivery_id
- attempt_number
- http_status
- duration_ms
- error_code
- sanitized_response
- attempted_at

## delivery_outbox

- id
- delivery_id
- status
- published_at
- created_at

## tenant_configs

- id
- tenant_id
- config_json
- version

## endpoint_configs

- id
- endpoint_id
- config_json
- version

## event_configs

- id
- tenant_id
- event_type
- config_json
- version

## audit_logs

- id
- tenant_id
- actor_id
- action
- resource_type
- resource_id
- metadata
- created_at

This is an initial logical model. Validate normalization, indexes, unique constraints, foreign keys, retention requirements and tenant isolation before finalizing migrations.

Use Flyway for database migrations.

Never depend on Hibernate schema generation for production database evolution.

# 7. Security Architecture

## Authentication

- JWT for dashboard users.
- API keys for REST integrations.
- Secure credential handling for Kafka integrations.

## Authorization

Use role-based access control.

Resolve tenant identity from authenticated credentials.

Never trust a frontend-provided tenant ID without authorization checks.

## HMAC

Sign webhook requests using HMAC-SHA256.

Include:

- Delivery ID.
- Event ID.
- Timestamp.
- Signature.

Define a canonical signing format and document it.

Provide signature verification examples for consumers.

## SSRF Protection

Because customers configure destination URLs, outbound HTTP requests are security-sensitive.

Implement:

- HTTPS preference and configurable protocol restrictions.
- Private and reserved IP rejection.
- Loopback and link-local rejection.
- Cloud metadata endpoint protection.
- DNS resolution validation.
- Redirect target validation.
- DNS rebinding protection.
- Egress network restrictions.

Revalidate destinations where necessary to avoid DNS-based bypasses.

## Data Protection

- Hash API keys.
- Encrypt external Kafka credentials.
- Encrypt signing secrets at rest.
- Redact secrets from logs.
- Limit stored response payloads.
- Apply tenant-level access control.
- Record administrative actions.

# 8. Multi-Tenant Architecture

Start with a shared PostgreSQL database and shared schema.

All tenant-owned records must include tenant ownership.

Use:

- Tenant-aware repository queries.
- Database constraints.
- Authorization checks.
- Tenant-aware cache keys.
- Tenant-aware Kafka processing.
- Tenant-specific quotas.

Consider PostgreSQL Row-Level Security as an additional defense-in-depth measure, but do not assume it replaces application authorization.

Never use tenant identifiers from untrusted payloads as the sole source of identity.

# 9. Dashboard Architecture

React frontend communicates with authenticated Spring Boot management APIs.

Core pages:

1. Overview.
2. Endpoints.
3. Subscriptions.
4. Configuration.
5. Event Explorer.
6. Delivery Explorer.
7. Kafka Integrations.
8. API Credentials.
9. Team Management.
10. Audit History.

Use pagination and filtering for event and delivery history.

Never return unlimited payloads or logs.

Use server-side authorization for every operation.

# 10. Java SDK Architecture

Suggested Maven modules:

```text
hookflow-spring-boot-starter
|
+-- hookflow-core
|
+-- hookflow-rest-client
|
+-- hookflow-kafka-client
|
+-- hookflow-spring-boot-autoconfigure
```

Provide a common publishing abstraction.

REST publishing sends events to HookFlow's public ingestion API.

Kafka publishing sends events to a documented customer-to-HookFlow integration topic.

The external Kafka connector remains independently usable without the Java SDK.

SDK responsibilities must remain separate from delivery engine responsibilities.

Provide Spring Boot auto-configuration and sensible client defaults.

# 11. Initial Deployment Architecture

Use Docker Compose.

Initial containers:

- HookFlow backend application(s).
- PostgreSQL.
- Kafka in KRaft mode.
- Valkey.
- Prometheus.
- Grafana.
- React frontend.

Do not require Kubernetes.

Provide health checks, persistent volumes and development configuration.

Provide a single-command local startup experience where practical.

# 12. Suggested Repository Structure

```text
hookflow/
|
+-- backend/
|   |
|   +-- hookflow-api/
|   +-- hookflow-core/
|   +-- hookflow-ingestion/
|   +-- hookflow-event-processing/
|   +-- hookflow-delivery/
|   +-- hookflow-configuration/
|   +-- hookflow-security/
|
+-- sdk/
|   |
|   +-- hookflow-core-client/
|   +-- hookflow-rest-client/
|   +-- hookflow-kafka-client/
|   +-- hookflow-spring-boot-starter/
|
+-- frontend/
|
+-- infrastructure/
|   |
|   +-- docker/
|   +-- kafka/
|   +-- postgres/
|   +-- monitoring/
|
+-- sample-applications/
|
+-- load-tests/
|
+-- docs/
|   |
|   +-- PROJECT_VISION.md
|   +-- ARCHITECTURE_BLUEPRINT.md
|   +-- API_SPECIFICATION.md
|   +-- DATABASE_DESIGN.md
|   +-- ADR/
|
+-- README.md
```

The final structure may change after architecture review.

Avoid creating unnecessary deployable services merely because logical modules exist.

A modular monolith is acceptable for the initial implementation.

# 13. Critical Failure Scenarios to Test

The implementation must explicitly test:

1. PostgreSQL unavailable during event ingestion.
2. Kafka unavailable after event persistence.
3. Outbox publisher crashes after publishing.
4. Duplicate source Kafka records.
5. Duplicate REST requests with the same idempotency key.
6. Subscription resolver crashes during fan-out.
7. Delivery worker crashes after HTTP request but before success persistence.
8. External endpoint returns HTTP 500.
9. External endpoint returns HTTP 429.
10. External endpoint never responds.
11. Redis becomes unavailable.
12. Multiple workers attempt the same delivery.
13. Tenant exceeds rate limits.
14. Endpoint configuration changes during retry.
15. Tenant is suspended during delivery.
16. Customer Kafka credentials become invalid.
17. Kafka consumer restarts and reprocesses records.
18. Malicious endpoint attempts SSRF.

For every scenario, document expected behavior and implement appropriate tests.

# 14. Observability

Expose metrics such as:

- Events ingested.
- Events rejected.
- Outbox backlog.
- Kafka consumer lag.
- Deliveries attempted.
- Successful deliveries.
- Failed deliveries.
- Retry backlog.
- Delivery duration.
- HTTP response code distribution.
- Per-tenant delivery throughput.

Use Prometheus for metrics and Grafana for dashboards.

Avoid high-cardinality metric labels such as unique event IDs.

Use structured logs with correlation identifiers.

# 15. Performance and Benchmarking

Use k6 to simulate event publishing and delivery traffic.

Measure:

- Event ingestion throughput.
- REST response latency.
- Kafka ingestion throughput.
- Delivery throughput.
- P50/P95/P99 latency.
- Retry processing delay.
- Consumer lag.
- Database query performance.
- Worker resource utilization.

Compare Java virtual threads with bounded platform-thread execution.

Document actual benchmark conditions and results.

Never claim performance improvements without measurements.

# 16. Architecture Decision Records

Maintain ADRs for major decisions.

Initial ADRs:

- ADR-001: Modular Monolith vs Microservices.
- ADR-002: PostgreSQL as Durable Source of Truth.
- ADR-003: Kafka for Internal Event Distribution.
- ADR-004: Transactional Outbox Pattern.
- ADR-005: Multi-Tenant Shared Database.
- ADR-006: Hierarchical Delivery Configuration.
- ADR-007: At-Least-Once Delivery Semantics.
- ADR-008: Database-Backed Retry Scheduling.
- ADR-009: Java Virtual Threads Evaluation.
- ADR-010: REST and Kafka SDK Integration Strategy.

Every ADR must include context, alternatives, decision, consequences and status.

---

**Architectural principle:** Build the simplest architecture that guarantees the required correctness and reliability. Introduce additional infrastructure only when a clearly identified engineering requirement justifies it.