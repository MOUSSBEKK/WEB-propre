package fr.philo.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.web.client.RestClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Partie 5.7 — mesure des performances du calcul des degrés en faisant varier le nombre de Workers
 * et la taille du graphe. Désactivé par défaut (plusieurs minutes) :
 * <pre>./mvnw verify -pl integration-tests -am -Dit.test=GraphBenchmarkIT -Dbenchmark=true -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false</pre>
 * Résultats : {@code integration-tests/target/graph-benchmark.md}.
 */
@EnabledIfSystemProperty(named = "benchmark", matches = "true")
class GraphBenchmarkIT {

    private static final int[] WORKERS = {1, 2, 4, 6};
    private static final int[] EDGES = {100_000, 1_000_000, 4_000_000};
    private static final int RUNS = 3;

    @Test
    @DisplayName("temps du calcul des degrés selon le nombre de Workers et la taille du graphe")
    void benchmark() throws Exception {
        int philosophers = 7; // 1 Master + jusqu'à 6 Workers
        List<Integer> ports = Partie33JetonsIT.freePorts(philosophers);
        String peers = String.join(",", ports.stream().map(p -> "http://localhost:" + p).toList());
        StringBuilder table = new StringBuilder("| Arcs | Workers | Tâches | Temps distribué (ms) | Temps séquentiel (ms) | Accélération vs 1 Worker |\n|---|---|---|---|---|---|\n");
        try (TestCluster cluster = new TestCluster()) {
            for (int id = 0; id < philosophers; id++) {
                cluster.startPhilosopher(id, philosophers, "spoiled", Map.of(
                        "server.port", String.valueOf(ports.get(id)),
                        "philosopher.peers", peers,
                        "philosopher.auto-start", "false",
                        "philosopher.graph.task-timeout-ms", "120000"));
            }
            RestClient master = RestClient.create("http://localhost:" + ports.get(0));
            for (int edges : EDGES) {
                int vertices = edges / 10;
                double baseline = 0;
                for (int w : WORKERS) {
                    long total = 0;
                    long sequential = 0;
                    for (int run = 0; run < RUNS + 1; run++) { // le premier tour sert d'échauffement
                        JsonNode r = master.post().uri("/master/degree?vertices={v}&edges={e}&workers={w}&tasks={t}",
                                vertices, edges, w, 2 * w).retrieve().body(JsonNode.class);
                        if (run > 0) {
                            total += r.get("durationMs").asLong();
                            sequential += r.get("sequentialMs").asLong();
                        }
                    }
                    double avg = (double) total / RUNS;
                    if (w == 1) {
                        baseline = avg;
                    }
                    table.append(String.format("| %,d | %d | %d | %.0f | %.0f | %.2f |%n",
                            edges, w, 2 * w, avg, (double) sequential / RUNS, baseline / avg));
                }
            }
        }
        System.out.println(table);
        Files.writeString(Path.of("target", "graph-benchmark.md"), table.toString());
    }
}
