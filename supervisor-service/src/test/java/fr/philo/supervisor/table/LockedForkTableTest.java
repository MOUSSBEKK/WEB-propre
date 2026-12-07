package fr.philo.supervisor.table;

import fr.philo.common.Forks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Partie 3.2 — superviseur avec verrou")
class LockedForkTableTest {

    private static final int N = 5;

    @RepeatedTest(20)
    @DisplayName("5 demandes simultanées : au plus 2 accordées, aucune violation (même avec une pause dans la section critique)")
    void simultaneousRequestsAreSerialized() throws Exception {
        LockedForkTable table = new LockedForkTable(N, true, 2000, 2);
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
        start.countDown();
        int granted = 0;
        for (Future<Boolean> r : results) {
            granted += r.get(5, TimeUnit.SECONDS) ? 1 : 0;
        }
        pool.shutdown();

        assertThat(granted).isBetween(1, 2);
        assertThat(table.audit().violationCount()).isZero();
    }

    @Test
    @DisplayName("charge soutenue : 5 philosophes x 300 repas, aucune violation et aucun interblocage")
    void sustainedLoad() throws Exception {
        LockedForkTable table = new LockedForkTable(N, true, 2000, 0);
        int meals = 300;
        ExecutorService pool = Executors.newFixedThreadPool(N);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int p = 0; p < N; p++) {
            int philosopher = p;
            List<Integer> forks = Forks.ringPair(p, N);
            results.add(pool.submit(() -> {
                start.await();
                int eaten = 0;
                while (eaten < meals) {
                    if (table.acquireAll(philosopher, forks)) {
                        eaten++;
                        table.releaseAll(philosopher, forks);
                    } else {
                        Thread.yield();
                    }
                }
                return eaten;
            }));
        }
        start.countDown();
        for (Future<Integer> r : results) {
            // Un interblocage ferait expirer ce délai.
            assertThat(r.get(30, TimeUnit.SECONDS)).isEqualTo(meals);
        }
        pool.shutdown();
        assertThat(table.audit().violationCount()).isZero();
    }

    @Test
    @DisplayName("correction faille 4 : on ne peut pas rendre une fourchette qu'on ne détient pas")
    void releaseByNonOwnerIsRefused() {
        LockedForkTable table = new LockedForkTable(N, true, 2000, 0);
        assertThat(table.acquireAll(0, List.of(0, 1))).isTrue();
        assertThat(table.releaseAll(1, List.of(1, 2))).isFalse();
        assertThat(table.acquireAll(1, List.of(1, 2))).isFalse();
        assertThat(table.owner(1)).isZero();
        assertThat(table.audit().violationCount()).isZero();
    }

    @Test
    @DisplayName("correction faille 5 : on ne peut demander que ses propres fourchettes")
    void onlyOwnForks() {
        LockedForkTable table = new LockedForkTable(N, true, 2000, 0);
        assertThatThrownBy(() -> table.acquireAll(0, List.of(3, 4))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("correction faille 7 : redemander ce qu'on possède déjà répond « accordé » (idempotent)")
    void retryIsIdempotent() {
        LockedForkTable table = new LockedForkTable(N, true, 2000, 0);
        assertThat(table.acquireAll(2, List.of(2, 3))).isTrue();
        assertThat(table.acquireAll(2, List.of(2, 3))).isTrue();
        assertThat(table.audit().violationCount()).isZero();
    }

    @Test
    @DisplayName("équité : avec la règle d'ancienneté, P2 ne passe pas devant P1 qui attend depuis plus longtemps")
    void fairnessRule() {
        LockedForkTable fair = new LockedForkTable(N, true, 2000, 0);
        assertThat(fair.acquireAll(0, List.of(0, 1))).as("P0 mange").isTrue();
        assertThat(fair.acquireAll(1, List.of(1, 2))).as("P1 refusé : la 1 est prise, il attend").isFalse();
        assertThat(fair.acquireAll(2, List.of(2, 3))).as("P2 refusé : P1, plus ancien, attend la 2").isFalse();
        fair.releaseAll(0, List.of(0, 1));
        assertThat(fair.acquireAll(1, List.of(1, 2))).as("P1 mange enfin").isTrue();

        LockedForkTable unfair = new LockedForkTable(N, false, 2000, 0);
        unfair.acquireAll(0, List.of(0, 1));
        unfair.acquireAll(1, List.of(1, 2));
        assertThat(unfair.acquireAll(2, List.of(2, 3))).as("sans la règle, P2 double P1").isTrue();
        unfair.releaseAll(0, List.of(0, 1));
        assertThat(unfair.acquireAll(1, List.of(1, 2))).as("P1 toujours bloqué par P2").isFalse();
    }

    @Test
    @DisplayName("correction faille 8 : un philosophe lent n'est plus affamé par un voisin rapide")
    void slowPhilosopherIsNotStarved() throws Exception {
        int[] fairResult = race(new LockedForkTable(N, true, 2000, 0));
        int[] unfairResult = race(new LockedForkTable(N, false, 2000, 0));

        assertThat(fairResult[1]).as("repas du philosophe lent, mode équitable").isGreaterThanOrEqualTo(10);
        assertThat(unfairResult[1] * 10).as("mode non équitable : le lent est affamé").isLessThan(unfairResult[0]);
    }

    /** P0 (rapide) et P1 (lent, toutes les 20 ms) se disputent la fourchette 1 pendant 1 seconde. */
    private int[] race(LockedForkTable table) throws InterruptedException {
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicInteger fast = new AtomicInteger();
        AtomicInteger slow = new AtomicInteger();
        Thread p0 = new Thread(() -> {
            while (running.get()) {
                if (table.acquireAll(0, List.of(0, 1))) {
                    fast.incrementAndGet();
                    sleep(1);
                    table.releaseAll(0, List.of(0, 1));
                }
            }
        });
        Thread p1 = new Thread(() -> {
            while (running.get()) {
                if (table.acquireAll(1, List.of(1, 2))) {
                    slow.incrementAndGet();
                    sleep(1);
                    table.releaseAll(1, List.of(1, 2));
                }
                sleep(20);
            }
        });
        p0.start();
        p1.start();
        Thread.sleep(1000);
        running.set(false);
        p0.join();
        p1.join();
        assertThat(table.audit().violationCount()).isZero();
        return new int[]{fast.get(), slow.get()};
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
