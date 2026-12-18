# ADR-014 · Foundation runtime

Accepted for Phase 1. Use Java 25, Maven Wrapper 3.9.12 and Spring Boot 4.2.0 dependency management, including its Jupiter version. Aligning Spring modules, Kafka, Flyway, JDBC and test libraries through the parent reduces independent version overrides. The reviewed alternative was an isolated JUnit 5 stack, which adds compatibility testing and maintenance.

Start with one executable module. Additional feature modules enter when they own behavior. Use PostgreSQL 17, Kafka 4.2 in single-node KRaft mode, and Valkey 8 in development. Single-node replication enables local startup and provides no broker redundancy. PostgreSQL and Valkey image tags track patch updates within those lines. Release image digests and license inventory are pending release work.
