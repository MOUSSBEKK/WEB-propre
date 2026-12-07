package fr.philo.philosopher.zookeeper;

import fr.philo.common.Forks;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 3.4 — la stratégie ZooKeeper contre un VRAI serveur ZooKeeper embarqué ({@link TestingServer}).
 * Chaque philosophe a son propre client Curator, donc sa propre session, comme un processus séparé.
 */
@DisplayName("Partie 3.4 — verrous distribués ZooKeeper")
class ZookeeperForkStrategyTest {

    private static final int N = 5;
    private TestingServer server;
    private final List<CuratorFramework> clients = new ArrayList<>();

    @BeforeEach
    void startZookeeper() throws Exception {
        server = new TestingServer(true);
    }

    @AfterEach
    void stopZookeeper() throws Exception {
        clients.forEach(CuratorFramework::close);
        server.close();
    }

    private ZookeeperForkStrategy philosopher(int id) throws InterruptedException {
        CuratorFramework client = CuratorFrameworkFactory.builder()
                .connectString(server.getConnectString())
                .sessionTimeoutMs(3000)
                .retryPolicy(new ExponentialBackoffRetry(100, 5))
                .build();
        client.start();
        client.blockUntilConnected(10, TimeUnit.SECONDS);
        clients.add(client);
        return new ZookeeperForkStrategy(client, id, N);
    }

    @Test
    @DisplayName("5 philosophes x 20 repas : jamais deux mangeurs sur une fourchette, tous mangent")
    void safetyAndLiveness() throws Exception {
        AtomicIntegerArray eaters = new AtomicIntegerArray(N);
        AtomicInteger violations = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(N);
        List<Future<Integer>> results = new ArrayList<>();
        for (int p = 0; p < N; p++) {
            ZookeeperForkStrategy strategy = philosopher(p);
            results.add(pool.submit(() -> {
                int meals = 0;
                while (meals < 20) {
                    List<Integer> forks = strategy.acquire();
                    for (int f : forks) {
                        if (eaters.incrementAndGet(f) > 1) {
                            violations.incrementAndGet();
                        }
                    }
                    Thread.sleep(ThreadLocalRandom.current().nextInt(3));
                    for (int f : forks) {
                        eaters.decrementAndGet(f);
                    }
                    strategy.release(forks);
                    meals++;
                }
                return meals;
            }));
        }
        for (Future<Integer> r : results) {
            assertThat(r.get(60, TimeUnit.SECONDS)).isEqualTo(20);
        }
        pool.shutdown();
        assertThat(violations.get()).isZero();
    }

    @Test
    @DisplayName("ruée simultanée : grâce à l'ordre croissant des verrous, aucun interblocage")
    void orderedLocksPreventDeadlock() throws Exception {
        CyclicBarrier together = new CyclicBarrier(N);
        ExecutorService pool = Executors.newFixedThreadPool(N);
        List<Future<?>> results = new ArrayList<>();
        for (int p = 0; p < N; p++) {
            ZookeeperForkStrategy strategy = philosopher(p);
            results.add(pool.submit(() -> {
                for (int round = 0; round < 10; round++) {
                    together.await(10, TimeUnit.SECONDS); // tout le monde a faim au même instant
                    List<Integer> forks = strategy.acquire();
                    strategy.release(forks);
                }
                return null;
            }));
        }
        for (Future<?> r : results) {
            r.get(60, TimeUnit.SECONDS); // un interblocage ferait expirer ce délai
        }
        pool.shutdown();
    }

    @Test
    @DisplayName("panne : la session expire, ZooKeeper libère les fourchettes… mais l'ancien détenteur croit encore les avoir")
    void sessionExpiryReleasesForks() throws Exception {
        ZookeeperForkStrategy p0 = philosopher(0);
        ZookeeperForkStrategy p1 = philosopher(1);
        assertThat(p0.acquire()).containsExactly(0, 1);

        CompletableFuture<List<Integer>> p1Eats = CompletableFuture.supplyAsync(() -> {
            try {
                return p1.acquire(); // veut les fourchettes 1 et 2 : bloqué par P0
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        Thread.sleep(500);
        assertThat(p1Eats).as("P1 attend tant que P0 détient la fourchette 1").isNotDone();

        // P0 "plante" : sa session expire (comme après un crash ou une longue pause GC).
        clients.get(0).getZookeeperClient().getZooKeeper().getTestable().injectSessionExpiration();

        assertThat(p1Eats.get(15, TimeUnit.SECONDS)).containsExactly(1, 2);
        await().atMost(Duration.ofSeconds(10)).until(p0::isLockPossiblyLost);
        // Le danger : localement, P0 croit toujours détenir la fourchette 1 que P1 utilise.
        assertThat(p0.believesItHolds(1)).isTrue();
        assertThat(Forks.ringPair(1, N)).contains(1);
    }
}
