package io.hookflow;

import java.util.Collection;
import java.util.List;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.Node;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KafkaClusterHealthIndicatorTest {
    @Test
    void emptyClusterCannotAcceptTraffic() {
        assertEquals(Status.DOWN, probe(List.of()));
    }

    @Test
    void reachableBrokerMakesClusterReady() {
        assertEquals(Status.UP, probe(List.of(new Node(1, "kafka", 9092))));
    }

    private Status probe(Collection<Node> nodes) {
        var admin = mock(Admin.class);
        var cluster = mock(DescribeClusterResult.class);
        when(admin.describeCluster(any(DescribeClusterOptions.class))).thenReturn(cluster);
        when(cluster.nodes()).thenReturn(KafkaFuture.completedFuture(nodes));
        return new KafkaClusterHealthIndicator().kafkaCluster(admin).health().getStatus();
    }
}