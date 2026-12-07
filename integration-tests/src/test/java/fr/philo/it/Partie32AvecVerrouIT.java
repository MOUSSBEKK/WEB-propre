package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import fr.philo.supervisor.SupervisorApplication;
import fr.philo.supervisor.table.ForkTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 3.2 — même expérience qu'en 3.1, mais avec le superviseur VERROUILLÉ.
 * Même avec une pause dans la section critique, plus aucune violation, plus d'interblocage,
 * et tout le monde mange autant.
 */
class Partie32AvecVerrouIT {

    private static final int N = 5;
    private static final int MEALS = 8;

    @Test
    @DisplayName("avec verrou : chacun fait ses 8 repas, zéro violation, répartition équitable")
    void lockedSupervisorIsSafeAndFair() {
        try (TestCluster cluster = new TestCluster()) {
            cluster.startMonitor();
            ConfigurableApplicationContext supervisor = cluster.start(SupervisorApplication.class,
                    SupervisorApplication.CONFIG_NAME, "supervisor.mode=locked", "supervisor.forks=" + N,
                    "supervisor.race-window-ms=5");
            for (int id = 0; id < N; id++) {
                cluster.startPhilosopher(id, N, "supervisor", Map.of(
                        "philosopher.supervisor-url", TestCluster.url(supervisor),
                        "philosopher.poll-ms", "5",
                        "philosopher.meals", String.valueOf(MEALS)));
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> {
                MonitorSnapshot s = cluster.monitor().snapshot();
                return s.philosopherCount() == N && s.philosophers().stream().allMatch(p -> p.meals() == MEALS);
            });

            MonitorSnapshot s = cluster.monitor().snapshot();
            assertThat(supervisor.getBean(ForkTable.class).audit().violationCount()).isZero();
            assertThat(s.anomalyCounts()).isEmpty();
            assertThat(s.philosophers()).extracting(PhilosopherStatus::meals).containsOnly(MEALS);
            assertThat(s.jainIndex()).isEqualTo(1.0);
            // On n'affirme rien sur maxConcurrentEaters : ce compteur dépend de l'ordre d'arrivée des
            // événements au moniteur (approximatif). L'oracle par intervalles ci-dessus est exact.
        }
    }
}
