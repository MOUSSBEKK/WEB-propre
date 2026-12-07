package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 1 — philosophes gâtés : 5 instances indépendantes de philosopher-service et un moniteur,
 * qui communiquent par HTTP comme en production.
 */
class Partie1PhilosophesGatesIT {

    private static final int N = 5;

    @Test
    @DisplayName("5 philosophes gâtés mangent tous, plusieurs en même temps, sans anomalie")
    void spoiledPhilosophersEatTogether() {
        try (TestCluster cluster = new TestCluster()) {
            ConfigurableApplicationContext monitor = cluster.startMonitor();
            for (int id = 0; id < N; id++) {
                cluster.startPhilosopher(id, N, "spoiled", Map.of());
            }

            await().atMost(Duration.ofSeconds(20)).until(() -> {
                MonitorSnapshot s = cluster.monitor().snapshot();
                return s.philosopherCount() == N
                        && s.philosophers().stream().allMatch(p -> p.meals() >= 3);
            });

            MonitorSnapshot s = cluster.monitor().snapshot();
            // Aucune ressource partagée : plusieurs philosophes mangent en même temps.
            assertThat(s.maxConcurrentEaters()).isGreaterThanOrEqualTo(2);
            assertThat(s.anomalyCounts()).isEmpty();
            assertThat(s.philosophers()).extracting(PhilosopherStatus::strategy).containsOnly("spoiled");

            // L'API HTTP du moniteur répond aussi.
            String json = RestClient.create(TestCluster.url(monitor)).get().uri("/api/state")
                    .retrieve().body(String.class);
            assertThat(json).contains("\"philosopherCount\":" + N);
        }
    }
}
