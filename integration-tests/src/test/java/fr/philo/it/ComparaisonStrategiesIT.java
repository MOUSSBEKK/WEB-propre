package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import fr.philo.philosopher.token.ProtocolActor;
import fr.philo.philosopher.token.TokenProtocol;
import fr.philo.supervisor.SupervisorApplication;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Banc comparatif (parties 3.2, 3.3 et 3.4) : MÊME scénario pour les trois solutions correctes —
 * 5 philosophes, mêmes durées de réflexion et de repas, même durée de mesure.
 *
 * <p>Désactivé par défaut (il dure environ une minute). Pour le lancer :
 * <pre>./mvnw verify -pl integration-tests -am -Dit.test=ComparaisonStrategiesIT -Dbenchmark=true</pre>
 * Le tableau de résultats est écrit dans {@code integration-tests/target/comparaison.md}.
 */
@EnabledIfSystemProperty(named = "benchmark", matches = "true")
class ComparaisonStrategiesIT {

    private static final int N = 5;
    private static final long WARMUP_MS = 3_000;
    private static final long MEASURE_MS = 15_000;

    record Result(String strategy, double mealsPerSecond, double avgWaitMs, long maxWaitMs, double jain,
                  String messagesPerMeal) {
        String row() {
            return String.format("| %s | %.1f | %.0f | %d | %.3f | %s |",
                    strategy, mealsPerSecond, avgWaitMs, maxWaitMs, jain, messagesPerMeal);
        }
    }

    @Test
    @DisplayName("comparaison superviseur verrouillé / jetons / ZooKeeper")
    void compare() throws Exception {
        List<Result> results = new ArrayList<>();
        results.add(run("supervisor (3.2)"));
        results.add(run("token (3.3)"));
        results.add(run("zookeeper (3.4)"));

        StringBuilder table = new StringBuilder()
                .append("| Stratégie | Repas/s | Attente moy. (ms) | Attente max (ms) | Jain | Messages par repas |\n")
                .append("|---|---|---|---|---|---|\n");
        results.forEach(r -> table.append(r.row()).append('\n'));
        System.out.println(table);
        Files.writeString(Path.of("target", "comparaison.md"), table.toString());

        results.forEach(r -> assertThat(r.mealsPerSecond()).isPositive());
    }

    private Result run(String label) throws Exception {
        String strategy = label.substring(0, label.indexOf(' '));
        try (TestingServer zookeeper = new TestingServer(true);
             TestCluster cluster = new TestCluster()) {
            cluster.startMonitor("monitor.long-wait-ms=60000");
            Map<String, String> common = new HashMap<>();
            if (strategy.equals("supervisor")) {
                ConfigurableApplicationContext supervisor = cluster.start(SupervisorApplication.class,
                        SupervisorApplication.CONFIG_NAME, "supervisor.mode=locked", "supervisor.forks=" + N);
                common.put("philosopher.supervisor-url", TestCluster.url(supervisor));
                common.put("philosopher.poll-ms", "5");
            }
            if (strategy.equals("token")) {
                List<Integer> ports = Partie33JetonsIT.freePorts(N);
                common.put("philosopher.peers",
                        String.join(",", ports.stream().map(p -> "http://localhost:" + p).toList()));
                common.put("ports", ports.toString());
            }
            if (strategy.equals("zookeeper")) {
                common.put("philosopher.zookeeper.connect", zookeeper.getConnectString());
            }
            List<ConfigurableApplicationContext> philosophers = new ArrayList<>();
            for (int id = 0; id < N; id++) {
                Map<String, String> props = new HashMap<>(common);
                props.remove("ports");
                if (strategy.equals("token")) {
                    String[] ports = common.get("ports").replaceAll("[\\[\\] ]", "").split(",");
                    props.put("server.port", ports[id]);
                }
                philosophers.add(cluster.startPhilosopher(id, N, strategy, props));
            }

            Thread.sleep(WARMUP_MS);
            cluster.monitor().reset();
            long mealsBefore = tokenMessages(philosophers, strategy)[1];
            long messagesBefore = tokenMessages(philosophers, strategy)[0];
            Thread.sleep(MEASURE_MS);
            MonitorSnapshot s = cluster.monitor().snapshot();

            String perMeal = switch (strategy) {
                case "supervisor" -> "≈ 2 requêtes HTTP + réessais sur 409";
                case "zookeeper" -> "≈ 2 × (create + getChildren + delete) ZooKeeper";
                default -> {
                    long[] after = tokenMessages(philosophers, strategy);
                    yield String.format("%.1f messages HTTP",
                            (double) (after[0] - messagesBefore) / Math.max(1, after[1] - mealsBefore));
                }
            };
            return new Result(label, s.totalMeals() / (MEASURE_MS / 1000.0),
                    s.philosophers().stream().mapToDouble(PhilosopherStatus::avgWaitMs).average().orElse(0),
                    s.philosophers().stream().mapToLong(PhilosopherStatus::maxWaitMs).max().orElse(0),
                    s.jainIndex(), perMeal);
        }
    }

    /** [messages envoyés, repas] cumulés sur tous les philosophes (protocole par jetons uniquement). */
    private static long[] tokenMessages(List<ConfigurableApplicationContext> philosophers, String strategy) {
        if (!strategy.equals("token")) {
            return new long[]{0, 0};
        }
        long messages = 0;
        long meals = 0;
        for (ConfigurableApplicationContext p : philosophers) {
            TokenProtocol.State st = p.getBean(ProtocolActor.class).state();
            messages += (st.requestsBroadcast() + st.releasesBroadcast()) * (N - 1) + st.tokensSent();
            meals += st.meals();
        }
        return new long[]{messages, meals};
    }
}
