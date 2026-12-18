# HookFlow

HookFlow is a self-hosted webhook delivery platform in development. Phase 1 supplies the backend runtime and local infrastructure.

## Local startup

Install Docker Engine with Compose v2 and create a root `.env` containing `HOOKFLOW_DB_PASSWORD=<your-generated-local-password>`. Keep that value across restarts of the PostgreSQL volume. Optionally set `HOOKFLOW_PORT` if 8080 is in use.

```sh
docker compose up --build --wait
curl http://localhost:8080/actuator/health/readiness
docker compose logs app
docker compose down
```

Compose builds with OpenJDK 25 and runs PostgreSQL, a single KRaft broker, Valkey, and the application. Only the local HTTP port is published. Named volumes retain database and Kafka state across shutdowns. The app writes ECS JSON logs to stdout.

## Build

With JAVA_HOME pointing to a JDK 25 installation, run `./mvnw verify` or `.\mvnw.cmd verify` on Windows. Business modules will enter the reactor as their functionality lands.

See [implementation status](docs/IMPLEMENTATION_STATUS.md), [API specification](docs/API_SPECIFICATION.md), and [database design](docs/DATABASE_DESIGN.md).

Run `./mvnw -Pintegration verify` with Docker running to execute both the unit tests and the Testcontainers integration test. It starts isolated PostgreSQL, Kafka and Valkey containers, verifies the Flyway baseline, and calls the application's HTTP readiness endpoint.
