package fr.philo.philosopher.graph;

import fr.philo.graph.Degrees;
import fr.philo.graph.Graph;
import fr.philo.graph.Reachability;
import fr.philo.philosopher.graph.GraphMessages.DegreeReport;
import fr.philo.philosopher.graph.GraphMessages.ReachabilityReport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Partie 5 — le Master face à des Workers simulés en mémoire, dont on contrôle les pannes.
 */
@DisplayName("Partie 5 — Master : répartition, pannes, retards")
class MasterServiceTest {

    /** Faux Workers : "ok", "dead" (injoignable), "slow" (répond après un délai), "fragile" (meurt après 1 appel). */
    static final class FakeWorkers extends WorkerClient {
        final Map<String, String> behaviour = new ConcurrentHashMap<>();
        final Map<String, Reachability.Partition> stored = new ConcurrentHashMap<>();
        final AtomicInteger fragileCalls = new AtomicInteger();
        volatile long slowMs = 800;

        private void check(String worker) {
            String b = behaviour.getOrDefault(worker, "ok");
            if (b.equals("dead") || (b.equals("fragile") && fragileCalls.incrementAndGet() > 1)) {
                throw new IllegalStateException("Connection refused : " + worker);
            }
            if (b.equals("slow")) {
                try {
                    Thread.sleep(slowMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        @Override
        public Degrees.Partial degree(String worker, Degrees.Chunk chunk) {
            check(worker);
            return Degrees.compute(chunk);
        }

        @Override
        public void load(String worker, String jobId, Reachability.Partition partition) {
            check(worker);
            stored.put(worker + "|" + jobId + "|" + partition.index(), partition);
        }

        @Override
        public int[] expand(String worker, String jobId, int partition, int[] frontier) {
            check(worker);
            Reachability.Partition p = stored.get(worker + "|" + jobId + "|" + partition);
            if (p == null) {
                throw new IllegalStateException("partition inconnue sur " + worker);
            }
            return p.expand(frontier);
        }

        @Override
        public void forget(String worker, String jobId) {
            stored.keySet().removeIf(k -> k.startsWith(worker + "|" + jobId));
        }
    }

    private final FakeWorkers workers = new FakeWorkers();
    private final MasterService master = new MasterService(workers);
    private static final Duration TIMEOUT = Duration.ofMillis(200);

    @AfterEach
    void close() {
        master.close();
    }

    @Test
    @DisplayName("degrés : 3 Workers en bonne santé, résultat identique au calcul séquentiel")
    void healthyDegrees() {
        Graph g = Graph.random(5_000, 50_000, 1);
        DegreeReport report = master.degrees(g, List.of("w1", "w2", "w3"), 6, TIMEOUT, 5, true);

        assertThat(report.verified()).isTrue();
        assertThat(report.reassignments()).isZero();
        assertThat(report.tasksPerWorker().values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(6);
    }

    @Test
    @DisplayName("degrés : un Worker mort, ses tâches sont réattribuées, le résultat reste exact")
    void deadWorker() {
        workers.behaviour.put("w2", "dead");
        Graph g = Graph.random(5_000, 50_000, 2);
        DegreeReport report = master.degrees(g, List.of("w1", "w2", "w3"), 6, TIMEOUT, 5, true);

        assertThat(report.verified()).isTrue();
        assertThat(report.reassignments()).isGreaterThanOrEqualTo(2);
        assertThat(report.tasksPerWorker()).doesNotContainKey("w2");
    }

    @Test
    @DisplayName("degrés : un Worker lent répond APRÈS la réattribution, son résultat tardif est ignoré")
    void lateResultsAreIgnored() {
        workers.behaviour.put("w1", "slow");
        Graph g = Graph.random(5_000, 50_000, 3);
        DegreeReport report = master.degrees(g, List.of("w1", "w2"), 4, TIMEOUT, 5, true);

        assertThat(report.verified()).isTrue();
        assertThat(report.reassignments()).isPositive();
        // Les réponses tardives arrivent ensuite : elles sont comptées, jamais additionnées.
        await().atMost(Duration.ofSeconds(5)).until(() -> master.lastJobDuplicates() >= report.reassignments());
    }

    @Test
    @DisplayName("degrés : si tous les Workers sont morts, le calcul échoue proprement")
    void allWorkersDead() {
        workers.behaviour.put("w1", "dead");
        workers.behaviour.put("w2", "dead");
        Graph g = Graph.random(100, 1_000, 4);
        assertThatThrownBy(() -> master.degrees(g, List.of("w1", "w2"), 2, TIMEOUT, 3, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tentatives");
    }

    @Test
    @DisplayName("accessibilité : résultat identique au BFS séquentiel, accessible ou non")
    void reachability() {
        Graph g = Graph.random(3_000, 4_500, 5);
        for (int target = 0; target < 3_000; target += 271) {
            ReachabilityReport r = master.reachability(g, 0, target, List.of("w1", "w2", "w3"), TIMEOUT, 5, true);
            assertThat(r.verified()).as("0 → " + target).isTrue();
        }
    }

    @Test
    @DisplayName("accessibilité : un Worker mort dès le départ, sa partition est chargée ailleurs")
    void reachabilityWithDeadWorker() {
        workers.behaviour.put("w2", "dead");
        Graph g = Graph.random(3_000, 6_000, 6);
        ReachabilityReport r = master.reachability(g, 1, 2_999, List.of("w1", "w2", "w3"), TIMEOUT, 5, true);
        assertThat(r.verified()).isTrue();
        assertThat(r.reassignments()).isPositive();
    }

    @Test
    @DisplayName("accessibilité : un Worker meurt EN COURS de calcul, sa partition est déplacée et le BFS continue")
    void workerDiesDuringBfs() {
        workers.behaviour.put("w3", "fragile"); // accepte sa partition puis meurt
        Graph g = Graph.random(3_000, 9_000, 7);
        ReachabilityReport r = master.reachability(g, 0, 1_234, List.of("w1", "w2", "w3"), TIMEOUT, 5, true);
        assertThat(r.verified()).isTrue();
        assertThat(r.reassignments()).isPositive();
    }
}
