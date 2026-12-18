package io.hookflow;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FoundationIT {
    private static final String PASSWORD = UUID.randomUUID().toString();

    @Container
    static final GenericContainer<?> postgres = new GenericContainer<>("postgres:17-alpine")
            .withEnv("POSTGRES_USER", "hookflow")
            .withEnv("POSTGRES_PASSWORD", PASSWORD)
            .withExposedPorts(5432)
            .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2));

    @Container
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.2.0");

    @Container
    static final GenericContainer<?> valkey = new GenericContainer<>("valkey/valkey:8-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void connections(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:postgresql://" + postgres.getHost()
                + ":" + postgres.getMappedPort(5432) + "/hookflow");
        registry.add("spring.datasource.username", () -> "hookflow");
        registry.add("spring.datasource.password", () -> PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.data.redis.host", valkey::getHost);
        registry.add("spring.data.redis.port", () -> valkey.getMappedPort(6379));
    }

    @Test
    void migratedApplicationAcceptsTraffic(@LocalServerPort int port, @Autowired JdbcTemplate jdbc) throws Exception {
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success
                """, Integer.class));
        var probe = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health/readiness"))
                .timeout(Duration.ofSeconds(10)).build();
        assertEquals(200, HttpClient.newHttpClient().send(probe, HttpResponse.BodyHandlers.discarding()).statusCode());
    }
}
