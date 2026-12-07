package fr.philo.it;

import fr.philo.common.Forks;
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
 * Partie 2 — avec de vrais services : 5 philosophes naïfs, le superviseur et le moniteur.
 * On montre que le système finit en INTERBLOCAGE.
 */
class Partie2SuperviseurNaifIT {

    private static final int N = 5;

    @Test
    @DisplayName("5 philosophes naïfs finissent en interblocage, détecté par le moniteur")
    void naivePhilosophersDeadlock() {
        try (TestCluster cluster = new TestCluster()) {
            cluster.startMonitor("monitor.long-wait-ms=1500");
            ConfigurableApplicationContext supervisor = cluster.start(SupervisorApplication.class,
                    SupervisorApplication.CONFIG_NAME, "supervisor.mode=naive", "supervisor.forks=" + N);
            for (int id = 0; id < N; id++) {
                cluster.startPhilosopher(id, N, "naive", Map.of(
                        "philosopher.supervisor-url", TestCluster.url(supervisor),
                        "philosopher.poll-ms", "20",
                        // Garder la gauche 300 ms avant de demander la droite rend l'interblocage rapide.
                        "philosopher.pause-between-forks-ms", "300"));
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> cluster.monitor().snapshot().suspectedDeadlock());

            // Attente circulaire : chaque philosophe tient sa fourchette gauche et attend la droite.
            ForkTable table = supervisor.getBean(ForkTable.class);
            for (int p = 0; p < N; p++) {
                assertThat(table.owner(Forks.left(p, N))).as("propriétaire de la gauche de P" + p).isEqualTo(p);
            }
        }
    }
}
