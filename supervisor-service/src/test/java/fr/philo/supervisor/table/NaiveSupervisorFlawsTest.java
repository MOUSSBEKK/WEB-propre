package fr.philo.supervisor.table;

import fr.philo.common.Forks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Partie 2 — <b>recensement des failles</b> du superviseur naïf, demandé par le sujet.
 *
 * <p>Attention à la lecture : ces tests sont VERTS quand la faille EST démontrée.
 * Ils documentent un comportement fautif ; ils ne valident pas un comportement correct.
 * Les parties 3.2 et suivantes contiennent les tests qui prouvent que les failles sont corrigées.
 */
@DisplayName("Partie 2 — failles du superviseur naïf")
class NaiveSupervisorFlawsTest {

    private static final int N = 5;

    @Test
    @DisplayName("Faille 1 — TOCTOU : la réponse « disponible » est périmée au moment d'agir")
    void flaw1_checkThenActIsStale() {
        NaiveForkTable table = new NaiveForkTable(N, 0);

        assertThat(table.isAvailable(0)).as("P0 demande : libre").isTrue();
        assertThat(table.isAvailable(0)).as("P1 demande : libre").isTrue();
        assertThat(table.take(0, 1)).as("P1 la prend").isTrue();
        assertThat(table.take(0, 0)).as("P0, à qui on avait dit « libre », est refusé").isFalse();
    }

    @Test
    @DisplayName("Faille 2 — condition de course : la même fourchette est accordée à plusieurs philosophes")
    void flaw2_raceConditionGrantsTwice() throws Exception {
        // Fenêtre élargie à 20 ms entre "vérifier" et "agir" pour rendre la course systématique.
        NaiveForkTable table = new NaiveForkTable(N, 20);
        int contenders = 4;
        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int p = 0; p < contenders; p++) {
            int philosopher = p;
            results.add(pool.submit(() -> {
                start.await();
                return table.take(0, philosopher);
            }));
        }
        start.countDown(); // tout le monde part en même temps
        int granted = 0;
        for (Future<Boolean> r : results) {
            granted += r.get(5, TimeUnit.SECONDS) ? 1 : 0;
        }
        pool.shutdown();

        assertThat(granted).as("nombre de philosophes à qui la fourchette 0 a été accordée").isGreaterThan(1);
        assertThat(table.audit().violationCount()).isPositive();
    }

    @Test
    @DisplayName("Faille 3 — interblocage : chacun tient sa gauche et attend sa droite pour toujours")
    void flaw3_deadlock() throws Exception {
        NaiveForkTable table = new NaiveForkTable(N, 0);
        CyclicBarrier everyoneHoldsLeft = new CyclicBarrier(N);
        ExecutorService pool = Executors.newFixedThreadPool(N);
        List<Future<Boolean>> gotRight = new ArrayList<>();

        for (int p = 0; p < N; p++) {
            int philosopher = p;
            gotRight.add(pool.submit(() -> {
                int left = Forks.left(philosopher, N);
                int right = Forks.right(philosopher, N);
                while (!table.take(left, philosopher)) {
                    Thread.sleep(1);
                }
                everyoneHoldsLeft.await(); // scénario défavorable : tous ont leur gauche
                long deadline = System.currentTimeMillis() + 300;
                while (System.currentTimeMillis() < deadline) {
                    if (table.isAvailable(right) && table.take(right, philosopher)) {
                        return true;
                    }
                    Thread.sleep(5);
                }
                return false; // abandon après 300 ms : en vrai, il attendrait indéfiniment
            }));
        }
        for (Future<Boolean> r : gotRight) {
            assertThat(r.get(5, TimeUnit.SECONDS)).as("un philosophe a obtenu sa droite").isFalse();
        }
        pool.shutdown();

        // Attente circulaire : la droite de Pi est tenue par P(i+1), et la droite de P4 par P0.
        for (int p = 0; p < N; p++) {
            assertThat(table.owner(Forks.right(p, N))).isEqualTo((p + 1) % N);
        }
    }

    @Test
    @DisplayName("Faille 4 — un philosophe peut rendre une fourchette qu'il ne détient pas")
    void flaw4_releaseByNonOwner() {
        NaiveForkTable table = new NaiveForkTable(N, 0);

        assertThat(table.take(0, 0)).as("P0 mange avec la fourchette 0").isTrue();
        assertThat(table.release(0, 1)).as("P1 la « rend » sans l'avoir : accepté !").isTrue();
        assertThat(table.take(0, 4)).as("P4 l'obtient alors que P0 l'utilise encore").isTrue();

        assertThat(table.audit().holders().get(0)).containsExactlyInAnyOrder(0, 4);
        assertThat(table.audit().violationCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Faille 5 — un philosophe peut prendre une fourchette qui n'est pas la sienne")
    void flaw5_noAssignmentCheck() {
        NaiveForkTable table = new NaiveForkTable(N, 0);
        // P0 n'a droit qu'aux fourchettes 0 et 1, mais le superviseur ne vérifie rien.
        assertThat(table.take(3, 0)).isTrue();
        assertThat(table.owner(3)).isZero();
    }

    @Test
    @DisplayName("Faille 6 — un philosophe qui tombe en panne garde sa fourchette pour toujours")
    void flaw6_crashedHolderNeverReleases() {
        NaiveForkTable table = new NaiveForkTable(N, 0);
        assertThat(table.take(1, 0)).isTrue(); // P0 prend la fourchette 1 puis s'arrête brutalement

        for (int attempt = 0; attempt < 1000; attempt++) {
            assertThat(table.take(1, 1)).as("P1, tentative " + attempt).isFalse();
        }
        // Aucun bail (durée de validité) : rien ne libérera jamais la fourchette.
    }

    @Test
    @DisplayName("Faille 7 — réessai non idempotent : le propriétaire se voit refuser sa propre fourchette")
    void flaw7_retryIsNotIdempotent() {
        NaiveForkTable table = new NaiveForkTable(N, 0);
        assertThat(table.take(2, 2)).as("accordée, mais supposons la réponse perdue").isTrue();
        assertThat(table.take(2, 2)).as("P2 réessaie : refusé alors qu'il est propriétaire").isFalse();
        // P2 croit avoir échoué : il ne mangera pas et ne la rendra jamais.
    }

    @Test
    @DisplayName("Faille 8 — famine : sans file d'attente, le plus rapide gagne presque toujours")
    void flaw8_starvation() throws Exception {
        NaiveForkTable table = new NaiveForkTable(N, 0);
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicInteger fastMeals = new AtomicInteger();
        AtomicInteger slowMeals = new AtomicInteger();

        // P0 reprend la fourchette dès qu'il l'a rendue ; P1 interroge toutes les 20 ms.
        Thread fast = new Thread(() -> {
            while (running.get()) {
                if (table.take(1, 0)) {
                    fastMeals.incrementAndGet();
                    sleep(1);
                    table.release(1, 0);
                }
            }
        });
        Thread slow = new Thread(() -> {
            while (running.get()) {
                if (table.isAvailable(1) && table.take(1, 1)) {
                    slowMeals.incrementAndGet();
                    sleep(1);
                    table.release(1, 1);
                }
                sleep(20);
            }
        });
        fast.start();
        slow.start();
        Thread.sleep(1000);
        running.set(false);
        fast.join();
        slow.join();

        assertThat(fastMeals.get()).isGreaterThan(50);
        assertThat(slowMeals.get() * 10).as("repas de P1 (x10) comparés à ceux de P0").isLessThan(fastMeals.get());
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
