package fr.philo.supervisor.table;

import fr.philo.common.Forks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Partie 3.1 — demande des deux fourchettes d'un coup, SANS verrou.
 */
@DisplayName("Partie 3.1 — les deux fourchettes d'un coup, sans verrou")
class UnlockedAcquireAllTest {

    private static final int N = 5;

    @Test
    @DisplayName("en séquentiel, le « tout ou rien » supprime l'interblocage : personne ne tient une seule fourchette")
    void allOrNothingRemovesHoldAndWait() {
        NaiveForkTable table = new NaiveForkTable(N, 0);
        int granted = 0;
        for (int p = 0; p < N; p++) {
            if (table.acquireAll(p, Forks.ringPair(p, N))) {
                granted++;
            }
        }
        // Autour d'une table de 5, au plus 2 philosophes peuvent manger en même temps.
        assertThat(granted).isEqualTo(2);
        // Ceux qui ont été refusés ne tiennent AUCUNE fourchette : pas de détention et attente.
        for (int p = 0; p < N; p++) {
            int philosopher = p;
            long held = Forks.ringPair(p, N).stream().filter(f -> table.owner(f) == philosopher).count();
            assertThat(held).as("fourchettes tenues par P" + p).isIn(0L, 2L);
        }
        assertThat(table.audit().violationCount()).isZero();
    }

    @Test
    @DisplayName("en concurrence, sans verrou, deux voisins obtiennent la fourchette qu'ils partagent")
    void concurrentRequestsBreakMutualExclusion() throws Exception {
        NaiveForkTable table = new NaiveForkTable(N, 20); // fenêtre de course élargie
        ExecutorService pool = Executors.newFixedThreadPool(N);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int p = 0; p < N; p++) {
            int philosopher = p;
            results.add(pool.submit(() -> {
                start.await();
                return table.acquireAll(philosopher, Forks.ringPair(philosopher, N));
            }));
        }
        start.countDown(); // les 5 requêtes arrivent "en même temps", comme 5 threads Tomcat
        int granted = 0;
        for (Future<Boolean> r : results) {
            granted += r.get(5, TimeUnit.SECONDS) ? 1 : 0;
        }
        pool.shutdown();

        assertThat(granted).as("philosophes autorisés à manger en même temps").isGreaterThan(2);
        assertThat(table.audit().violationCount()).isPositive();
    }
}
