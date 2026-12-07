package fr.philo.it;

import com.fasterxml.jackson.databind.JsonNode;
import fr.philo.philosopher.chaos.ChaosFilter;
import fr.philo.philosopher.chaos.ChaosSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Partie 5 — Master–Worker avec de VRAIS services : le philosophe P0 est le Master, P1 à P3 ses Workers.
 * Les philosophes ne dînent pas ici (auto-start désactivé) : ils calculent.
 */
class Partie5MasterWorkerIT {

    private static final int N = 4;

    @Test
    @DisplayName("degrés et accessibilité distribués : exacts, même avec un Worker injoignable et un Worker très lent")
    void masterWorker() throws Exception {
        List<Integer> ports = Partie33JetonsIT.freePorts(N);
        String peers = String.join(",", ports.stream().map(p -> "http://localhost:" + p).toList());
        try (TestCluster cluster = new TestCluster()) {
            List<ConfigurableApplicationContext> philosophers = new ArrayList<>();
            for (int id = 0; id < N; id++) {
                philosophers.add(cluster.startPhilosopher(id, N, "spoiled", Map.of(
                        "server.port", String.valueOf(ports.get(id)),
                        "philosopher.peers", peers,
                        "philosopher.auto-start", "false",
                        "philosopher.chaos.enabled", "true",
                        "philosopher.graph.task-timeout-ms", "1500")));
            }
            RestClient masterApi = RestClient.create("http://localhost:" + ports.get(0));

            // 1. Tout va bien.
            JsonNode ok = masterApi.post().uri("/master/degree?vertices=20000&edges=200000&tasks=9")
                    .retrieve().body(JsonNode.class);
            assertThat(ok.get("verified").asBoolean()).isTrue();
            assertThat(ok.get("reassignments").asInt()).isZero();
            assertThat(ok.get("tasksPerWorker").size()).isEqualTo(3);

            // 2. P2 injoignable, P3 répond en 3 s alors que le délai par tâche est de 1,5 s.
            philosophers.get(2).getBean(ChaosFilter.class).apply(new ChaosSettings(true, 0, 0));
            philosophers.get(3).getBean(ChaosFilter.class).apply(new ChaosSettings(false, 3000, 0));
            JsonNode faulty = masterApi.post().uri("/master/degree?vertices=20000&edges=200000&tasks=9")
                    .retrieve().body(JsonNode.class);
            assertThat(faulty.get("verified").asBoolean()).as("résultat exact malgré les pannes").isTrue();
            assertThat(faulty.get("reassignments").asInt()).isPositive();

            // 3. Accessibilité avec P2 toujours injoignable.
            philosophers.get(3).getBean(ChaosFilter.class).apply(ChaosSettings.NONE);
            for (int target : new int[]{1, 5000, 19999}) {
                JsonNode r = masterApi.post()
                        .uri("/master/reachability?vertices=20000&edges=30000&source=0&target=" + target)
                        .retrieve().body(JsonNode.class);
                assertThat(r.get("verified").asBoolean()).as("0 → " + target).isTrue();
            }
        }
    }
}
