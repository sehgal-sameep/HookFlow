# HookFlow

HookFlow is a self-hosted webhook delivery platform in development. The backend currently supports tenant registration, dashboard authentication and tenant-scoped integration credentials.

## Local startup

Install Docker Engine with Compose v2 and create a root `.env` containing `HOOKFLOW_DB_PASSWORD=<your-generated-local-password>`. Also set `HOOKFLOW_JWT_SECRET` to the base64 encoding of 32 independently generated random bytes (for example, generate it locally with `openssl rand -base64 32`). Keep both values across restarts. Optionally set `HOOKFLOW_PORT` if 8080 is in use.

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

Run `./mvnw -Pintegration verify` with Docker running to execute both the unit tests and the Testcontainers integration suite. It exercises Flyway, HTTP readiness, authentication, tenant isolation, membership changes, and the API key lifecycle against isolated infrastructure.
