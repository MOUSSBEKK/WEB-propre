package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 4 — Testcontainers : un VRAI serveur ZooKeeper dans un conteneur Docker (image officielle).
 * Pendant que les philosophes mangent, on MET LE SERVEUR EN PAUSE (comme une panne réseau ou un
 * serveur figé) moins longtemps que le délai de session : les sessions survivent et tout repart.
 *
 * <p>Ignoré automatiquement si Docker n'est pas disponible.
 */
@Testcontainers(disabledWithoutDocker = true)
class ZookeeperConteneurIT {

    private static final int N = 5;
    private static final int MEALS = 8;

    @Container
    private static final GenericContainer<?> ZOOKEEPER = new GenericContainer<>("zookeeper:3.9")
            .withExposedPorts(2181);

    @Test
    @DisplayName("ZooKeeper en conteneur, mis en pause 2 s en plein repas : aucune violation, tout le monde finit")
    void zookeeperPausedDuringMeals() throws Exception {
        String connect = ZOOKEEPER.getHost() + ":" + ZOOKEEPER.getMappedPort(2181);
        try (TestCluster cluster = new TestCluster()) {
            cluster.startMonitor("monitor.long-wait-ms=60000");
            for (int id = 0; id < N; id++) {
                cluster.startPhilosopher(id, N, "zookeeper", Map.of(
                        "philosopher.zookeeper.connect", connect,
                        "philosopher.zookeeper.session-timeout-ms", "10000",
                        "philosopher.meals", String.valueOf(MEALS)));
            }
            await().atMost(Duration.ofSeconds(30)).until(() -> cluster.monitor().snapshot().totalMeals() >= 5);

            var docker = ZOOKEEPER.getDockerClient();
            docker.pauseContainerCmd(ZOOKEEPER.getContainerId()).exec();   // le serveur ne répond plus
            Thread.sleep(2000);
            docker.unpauseContainerCmd(ZOOKEEPER.getContainerId()).exec(); // il revient

            await().atMost(Duration.ofSeconds(90)).until(() -> {
                MonitorSnapshot s = cluster.monitor().snapshot();
                return s.philosopherCount() == N && s.philosophers().stream().allMatch(p -> p.meals() == MEALS);
            });
            assertThat(cluster.monitor().snapshot().anomalyCounts()).isEmpty();
        }
    }
}
