package fr.philo.philosopher.token;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Le protocole complet (N acteurs) sur un réseau simulé hostile.
 *
 * <p>L'<b>oracle</b> est un compteur global, hors protocole : pour chaque fourchette, combien de
 * philosophes sont en train de manger avec elle. S'il dépasse 1, l'exclusion mutuelle est violée.
 * Un interblocage ou une famine se traduit par un {@code hungry(...).get(...)} qui expire.
 */
@DisplayName("Partie 3.3 — protocole par jetons en simulation (désordre, doublons, coupures)")
class TokenSimulationTest {

    /** Résultat d'une simulation. */
    record Outcome(int[] meals, int violations, long messages, long maxWaitMs) {
        int totalMeals() {
            int total = 0;
            for (int m : meals) {
                total += m;
            }
            return total;
        }

        double jain() {
            double sum = 0;
            double squares = 0;
            for (int m : meals) {
                sum += m;
                squares += (double) m * m;
            }
            return squares == 0 ? 1 : sum * sum / (meals.length * squares);
        }
    }

    /**
     * Fait tourner N philosophes : soit un nombre fixe de repas, soit pendant une durée donnée.
     */
    private Outcome run(SimulatedNetwork network, ForkAssignmentRule rule, int mealsEach, long durationMs)
            throws Exception {
        int n = network.size();
        AtomicIntegerArray eatersPerFork = new AtomicIntegerArray(n);
        AtomicInteger violations = new AtomicInteger();
        AtomicBoolean running = new AtomicBoolean(true);
        long[] maxWait = new long[n];
        int[] meals = new int[n];
        ExecutorService pool = Executors.newFixedThreadPool(n);
        List<Future<?>> futures = new ArrayList<>();

        for (int p = 0; p < n; p++) {
            int id = p;
            futures.add(pool.submit(() -> {
                ThreadLocalRandom random = ThreadLocalRandom.current();
                while (running.get() && (mealsEach == 0 || meals[id] < mealsEach)) {
                    Thread.sleep(random.nextInt(2));                  // penser
                    List<Integer> forks = rule.forksFor(id);
                    long hungryAt = System.currentTimeMillis();
                    network.actor(id).hungry(forks).get(20, TimeUnit.SECONDS); // expire = interblocage/famine
                    maxWait[id] = Math.max(maxWait[id], System.currentTimeMillis() - hungryAt);
                    for (int f : forks) {
                        if (eatersPerFork.incrementAndGet(f) > 1) {
                            violations.incrementAndGet();
                        }
                    }
                    Thread.sleep(random.nextInt(2));                  // manger
                    for (int f : forks) {
                        eatersPerFork.decrementAndGet(f);
                    }
                    meals[id]++;
                    network.actor(id).done();
                }
                return null;
            }));
        }
        if (durationMs > 0) {
            Thread.sleep(durationMs);
            running.set(false);
        }
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        long max = 0;
        for (long w : maxWait) {
            max = Math.max(max, w);
        }
        return new Outcome(meals, violations.get(), network.originalMessages(), max);
    }

    @Test
    @DisplayName("5 philosophes, règle de la table ronde, 150 repas chacun : sûreté et vivacité")
    void ringRule() throws Exception {
        try (SimulatedNetwork network = new SimulatedNetwork(5, 3, 0.1)) {
            Outcome outcome = run(network, ForkAssignmentRule.ring(5), 150, 0);
            assertThat(outcome.violations()).isZero();
            assertThat(outcome.meals()).containsOnly(150);
        }
    }

    @Test
    @DisplayName("7 philosophes, deux fourchettes QUELCONQUES tirées au hasard : sûreté et vivacité")
    void randomRule() throws Exception {
        try (SimulatedNetwork network = new SimulatedNetwork(7, 3, 0.1)) {
            Outcome outcome = run(network, ForkAssignmentRule.random(7, new Random(42)), 100, 0);
            assertThat(outcome.violations()).isZero();
            assertThat(outcome.meals()).containsOnly(100);
        }
    }

    @Test
    @DisplayName("réseau très hostile : 50 % de doublons et jusqu'à 15 ms de désordre")
    void hostileNetwork() throws Exception {
        try (SimulatedNetwork network = new SimulatedNetwork(5, 15, 0.5)) {
            Outcome outcome = run(network, ForkAssignmentRule.ring(5), 40, 0);
            assertThat(outcome.violations()).isZero();
            assertThat(outcome.meals()).containsOnly(40);
        }
    }

    @Test
    @DisplayName("coupure réseau temporaire : le protocole reste sûr pendant la coupure et repart après")
    void temporaryPartition() throws Exception {
        try (SimulatedNetwork network = new SimulatedNetwork(5, 2, 0.0)) {
            // P0 et P1 ne peuvent plus se parler pendant 300 ms.
            network.cut(0, 1);
            network.cut(1, 0);
            Thread healer = new Thread(() -> {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                network.heal();
            });
            healer.start();
            Outcome outcome = run(network, ForkAssignmentRule.ring(5), 30, 0);
            healer.join();
            assertThat(outcome.violations()).isZero();
            assertThat(outcome.meals()).containsOnly(30);
        }
    }

    @Test
    @DisplayName("limite assumée : un philosophe qui meurt en mangeant emporte ses jetons, ses voisins attendent indéfiniment")
    void crashedHolderBlocksNeighbours() throws Exception {
        try (SimulatedNetwork network = new SimulatedNetwork(5, 1, 0.0)) {
            network.actor(2).hungry(List.of(2, 3)).get(5, TimeUnit.SECONDS); // P2 mange avec F2 et F3…
            // … puis "meurt" : il n'appellera jamais done(), ses jetons ne reviendront jamais.
            var p1 = network.actor(1).hungry(List.of(1, 2));
            var p3 = network.actor(3).hungry(List.of(3, 4));
            Thread.sleep(1000);
            assertThat(p1).as("P1 attend F2 pour toujours").isNotDone();
            assertThat(p3).as("P3 attend F3 pour toujours").isNotDone();
            // C'est la limite qu'un outil comme ZooKeeper (sessions + znodes éphémères) lève : partie 3.4.
        }
    }

    @Test
    @DisplayName("équité : sur 2 secondes de forte concurrence, les repas sont répartis équitablement (Jain > 0,9)")
    void fairness() throws Exception {
        try (SimulatedNetwork network = new SimulatedNetwork(5, 2, 0.0)) {
            Outcome outcome = run(network, ForkAssignmentRule.ring(5), 0, 2000);
            assertThat(outcome.violations()).isZero();
            assertThat(outcome.jain()).isGreaterThan(0.9);
            // Coût en messages : (N-1) REQUEST + (N-1) RELEASE + quelques TOKEN par repas.
            double perMeal = (double) outcome.messages() / outcome.totalMeals();
            System.out.printf("Repas : %s  Jain = %.3f  messages/repas = %.1f  attente max = %d ms%n",
                    java.util.Arrays.toString(outcome.meals()), outcome.jain(), perMeal, outcome.maxWaitMs());
            assertThat(perMeal).isBetween(8.0, 14.0);
        }
    }
}
