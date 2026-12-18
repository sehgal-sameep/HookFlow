# ADR-001 · Modular backend

Accepted for the initial implementation. The REST and Kafka ingestion paths must commit canonical events and their outbox entries together. Delivery routing has a similar transaction boundary for deliveries and jobs.

Package the runtime in one Spring Boot application. Introduce feature libraries for identity, ingestion, endpoints, policy and delivery as their phases begin. Keep SDK modules independent of the backend. One migration history and one deployment unit simplify local operations and make transaction boundaries explicit.

Separate services could scale each stage independently, at the cost of deployments and network contracts before those costs are justified. Revisit runtime roles when measured queue lag or outbound resource usage warrants separate worker replicas.
