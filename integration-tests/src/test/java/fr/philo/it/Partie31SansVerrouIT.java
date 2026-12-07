package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.AnomalyType;
import fr.philo.supervisor.SupervisorApplication;
import fr.philo.supervisor.table.ForkTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.time.Duration;
import java.util.Map;

import static org.awaitility.Awaitility.await;

/**
 * Partie 3.1 — de vrais philosophes demandent leurs deux fourchettes d'un coup à un superviseur
 * SANS verrou. Les requêtes simultanées, traitées par plusieurs threads Tomcat, cassent
 * l'exclusion mutuelle : l'auditeur du superviseur ET l'oracle du moniteur le voient.
 */
class Partie31SansVerrouIT {

    private static final int N = 5;

    @Test
    @DisplayName("sans verrou, deux philosophes mangent avec la même fourchette (vu par le superviseur et le moniteur)")
    void unlockedSupervisorBreaksMutualExclusion() {
        try (TestCluster cluster = new TestCluster()) {
            cluster.startMonitor();
            ConfigurableApplicationContext supervisor = cluster.start(SupervisorApplication.class,
                    SupervisorApplication.CONFIG_NAME, "supervisor.mode=naive", "supervisor.forks=" + N,
                    "supervisor.race-window-ms=30");
            for (int id = 0; id < N; id++) {
                cluster.startPhilosopher(id, N, "supervisor", Map.of(
                        "philosopher.supervisor-url", TestCluster.url(supervisor),
                        "philosopher.poll-ms", "5"));
            }
            ForkTable table = supervisor.getBean(ForkTable.class);

            await().atMost(Duration.ofSeconds(60)).until(() ->
                    table.audit().violationCount() > 0
                            && cluster.monitor().snapshot().anomalyCounts().containsKey(AnomalyType.MUTUAL_EXCLUSION));
        }
    }
}
