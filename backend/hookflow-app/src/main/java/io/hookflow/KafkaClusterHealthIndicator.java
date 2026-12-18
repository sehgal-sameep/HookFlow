package io.hookflow;

import java.util.concurrent.ExecutionException;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaAdmin;

@Configuration(proxyBeanMethods = false)
class KafkaClusterHealthIndicator {
    @Bean(destroyMethod = "close")
    Admin kafkaProbeClient(KafkaAdmin kafkaAdmin) {
        return Admin.create(kafkaAdmin.getConfigurationProperties());
    }

    @Bean
    HealthIndicator kafkaCluster(Admin client) {
        return () -> {
            try {
                var options = new DescribeClusterOptions().timeoutMs(2000);
                var nodes = client.describeCluster(options).nodes().get();
                return nodes.isEmpty() ? Health.down().build() : Health.up().build();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return Health.down().build();
            } catch (ExecutionException unavailable) {
                return Health.down().build();
            }
        };
    }
}
