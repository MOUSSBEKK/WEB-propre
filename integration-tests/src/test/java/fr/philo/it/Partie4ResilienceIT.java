package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.philosopher.chaos.ChaosFilter;
import fr.philo.philosopher.chaos.ChaosSettings;
import fr.philo.philosopher.token.HttpTransport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 4 — résilience du protocole par jetons avec de VRAIS services : on injecte à chaud,
 * sur le philosophe P2, une indisponibilité, puis une lenteur avec des pertes de messages.
 * Attendu : aucune violation de l'exclusion mutuelle, et tout le monde finit ses repas une fois
 * les pannes terminées (les messages ont été retransmis).
 */
class Partie4ResilienceIT {

    private static final int N = 5;
    private static final int MEALS = 10;

    @Test
    @DisplayName("indisponibilité puis réseau lent et instable sur P2 : sûreté préservée, tout le monde finit")
    void tokenProtocolSurvivesInjectedFaults() throws Exception {
        List<Integer> ports = Partie33JetonsIT.freePorts(N);
        String peers = String.join(",", ports.stream().map(p -> "http://localhost:" + p).toList());

        try (TestCluster cluster = new TestCluster()) {
            cluster.startMonitor("monitor.long-wait-ms=60000");
            List<ConfigurableApplicationContext> philosophers = new ArrayList<>();
            for (int id = 0; id < N; id++) {
                philosophers.add(cluster.startPhilosopher(id, N, "token", Map.of(
                        "server.port", String.valueOf(ports.get(id)),
                        "philosopher.peers", peers,
                        "philosopher.token.max-backoff-ms", "300",
                        "philosopher.chaos.enabled", "true",
                        "philosopher.meals", String.valueOf(MEALS))));
            }
            ChaosFilter p2 = philosophers.get(2).getBean(ChaosFilter.class);

            p2.apply(new ChaosSettings(true, 0, 0));          // 1. P2 injoignable
            Thread.sleep(1500);
            p2.apply(new ChaosSettings(false, 200, 0.5));     // 2. P2 lent, un message sur deux perdu
            Thread.sleep(2000);
            p2.apply(ChaosSettings.NONE);                     // 3. retour à la normale

            await().atMost(Duration.ofSeconds(90)).until(() -> {
                MonitorSnapshot s = cluster.monitor().snapshot();
                return s.philosopherCount() == N && s.philosophers().stream().allMatch(p -> p.meals() == MEALS);
            });

            assertThat(cluster.monitor().snapshot().anomalyCounts()).as("anomalies").isEmpty();
            long failedAttempts = philosophers.stream()
                    .mapToLong(c -> c.getBean(HttpTransport.class).attemptsFailed()).sum();
            assertThat(failedAttempts).as("des envois ont échoué puis ont été retransmis").isPositive();
        }
    }
}
