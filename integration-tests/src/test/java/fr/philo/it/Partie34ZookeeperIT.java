package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 3.4 — 5 vrais philosophes coordonnés par un serveur ZooKeeper (embarqué pour le test).
 */
class Partie34ZookeeperIT {

    private static final int N = 5;
    private static final int MEALS = 6;

    @Test
    @DisplayName("5 philosophes avec verrous ZooKeeper : tous mangent, aucune violation")
    void zookeeperLocks() throws Exception {
        try (TestingServer zookeeper = new TestingServer(true);
             TestCluster cluster = new TestCluster()) {
            cluster.startMonitor();
            for (int id = 0; id < N; id++) {
                cluster.startPhilosopher(id, N, "zookeeper", Map.of(
                        "philosopher.zookeeper.connect", zookeeper.getConnectString(),
                        "philosopher.meals", String.valueOf(MEALS)));
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> {
                MonitorSnapshot s = cluster.monitor().snapshot();
                return s.philosopherCount() == N && s.philosophers().stream().allMatch(p -> p.meals() == MEALS);
            });

            MonitorSnapshot s = cluster.monitor().snapshot();
            assertThat(s.anomalyCounts()).isEmpty();
            assertThat(s.philosophers()).extracting(PhilosopherStatus::strategy).containsOnly("zookeeper");
        }
    }
}
