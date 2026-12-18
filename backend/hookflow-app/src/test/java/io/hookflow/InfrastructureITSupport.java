package io.hookflow;

import java.util.UUID;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;


@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class InfrastructureITSupport {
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
        registry.add("hookflow.jwt.secret", () -> java.util.Base64.getEncoder().encodeToString(PASSWORD.replace("-", "").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        registry.add("spring.datasource.url", () -> "jdbc:postgresql://" + postgres.getHost()
                + ":" + postgres.getMappedPort(5432) + "/hookflow");
        registry.add("spring.datasource.username", () -> "hookflow");
        registry.add("spring.datasource.password", () -> PASSWORD);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.data.redis.host", valkey::getHost);
        registry.add("spring.data.redis.port", () -> valkey.getMappedPort(6379));
    }

}