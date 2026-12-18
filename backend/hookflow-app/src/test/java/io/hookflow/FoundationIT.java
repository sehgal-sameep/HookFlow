package io.hookflow;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FoundationIT extends InfrastructureITSupport {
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
