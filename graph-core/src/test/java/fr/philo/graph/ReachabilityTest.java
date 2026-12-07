package fr.philo.graph;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Partie 5 — accessibilité dans un graphe orienté")
class ReachabilityTest {

    @Test
    @DisplayName("BFS séquentiel : chemin, distance, et sens des arcs respecté")
    void sequential() {
        // 0 → 1 → 2 → 3, et 4 isolé
        Graph g = new Graph(5, new int[]{0, 1, 2}, new int[]{1, 2, 3});
        assertThat(Reachability.sequential(g, 0, 3)).isEqualTo(new Reachability.Result(true, 3, 4, 3));
        assertThat(Reachability.sequential(g, 3, 0).reachable()).as("arcs orientés").isFalse();
        assertThat(Reachability.sequential(g, 0, 4).reachable()).isFalse();
        assertThat(Reachability.sequential(g, 2, 2).distance()).as("k = 0").isZero();
    }

    @Test
    @DisplayName("les partitions se répartissent tous les sommets et retrouvent tous les successeurs")
    void partitionsCoverGraph() {
        Graph g = Graph.random(500, 3000, 3);
        int partitions = 4;
        long totalSuccessors = 0;
        for (int p = 0; p < partitions; p++) {
            Reachability.Partition part = Reachability.partition(g, p, partitions);
            for (int v : part.vertices()) {
                assertThat(Reachability.partitionOf(v, partitions)).isEqualTo(p);
            }
            totalSuccessors += part.expand(part.vertices()).length;
        }
        assertThat(totalSuccessors).isEqualTo(3000);
    }

    @Test
    @DisplayName("BFS par niveaux sur partitions = BFS séquentiel (simulation locale du Master)")
    void levelSynchronousEqualsSequential() {
        Graph g = Graph.random(2000, 4000, 9);
        int partitions = 3;
        Reachability.Partition[] parts = IntStream.range(0, partitions)
                .mapToObj(p -> Reachability.partition(g, p, partitions)).toArray(Reachability.Partition[]::new);
        for (int t = 0; t < 2000; t += 97) {
            assertThat(levelSynchronous(g.vertexCount(), parts, 0, t))
                    .as("0 → " + t).isEqualTo(Reachability.sequential(g, 0, t).reachable());
        }
    }

    private static boolean levelSynchronous(int n, Reachability.Partition[] parts, int s, int t) {
        BitSet visited = new BitSet(n);
        visited.set(s);
        int[] frontier = {s};
        while (frontier.length > 0 && !visited.get(t)) {
            BitSet next = new BitSet(n);
            for (Reachability.Partition part : parts) {
                int[] mine = IntStream.of(frontier)
                        .filter(v -> Reachability.partitionOf(v, parts.length) == part.index()).toArray();
                for (int w : part.expand(mine)) {
                    if (!visited.get(w)) {
                        next.set(w);
                    }
                }
            }
            visited.or(next);
            frontier = next.stream().toArray();
        }
        return visited.get(t);
    }

    @Test
    @DisplayName("une partition refuse un sommet qui ne lui appartient pas")
    void wrongPartition() {
        Graph g = Graph.random(10, 20, 1);
        Reachability.Partition part = Reachability.partition(g, 0, 2);
        assertThatThrownBy(() -> part.expand(new int[]{3})).isInstanceOf(IllegalArgumentException.class);
    }
}
