package fr.philo.graph;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Partie 5 — degrés par partitionnement des arcs")
class DegreesTest {

    @Test
    @DisplayName("le découpage couvre chaque arc exactement une fois")
    void splitCoversEachEdgeOnce() {
        Graph g = Graph.random(100, 1003, 1);
        List<Degrees.Chunk> chunks = Degrees.split(g, 7);
        assertThat(chunks).hasSize(7);
        assertThat(chunks.stream().mapToInt(c -> c.src().length).sum()).isEqualTo(1003);
    }

    @Test
    @DisplayName("somme des résultats partiels = calcul séquentiel, même avec des arcs entre partitions")
    void distributedEqualsSequential() {
        Graph g = Graph.random(1000, 20_000, 42);
        List<Degrees.Partial> partials = new ArrayList<>();
        for (Degrees.Chunk chunk : Degrees.split(g, 13)) {
            partials.add(Degrees.compute(chunk));
        }
        Degrees.Result distributed = Degrees.merge(g.vertexCount(), partials);
        Degrees.Result sequential = Degrees.sequential(g);
        assertThat(distributed.outDegree()).isEqualTo(sequential.outDegree());
        assertThat(distributed.inDegree()).isEqualTo(sequential.inDegree());
    }

    @Test
    @DisplayName("un arc qui relie deux « partitions » n'est compté qu'une fois ; une boucle compte 2")
    void crossEdgesAndLoops() {
        // 0 → 1 dans le bloc 0, 1 → 0 dans le bloc 1, boucle 2 → 2 dans le bloc 2
        Graph g = new Graph(3, new int[]{0, 1, 2}, new int[]{1, 0, 2});
        List<Degrees.Partial> partials = Degrees.split(g, 3).stream().map(Degrees::compute).toList();
        Degrees.Result r = Degrees.merge(3, partials);
        assertThat(r.degree(0)).isEqualTo(2);
        assertThat(r.degree(1)).isEqualTo(2);
        assertThat(r.degree(2)).isEqualTo(2);
    }

    @Test
    @DisplayName("fusionner deux fois le même résultat partiel fausse le résultat : d'où la déduplication par tâche")
    void duplicatePartialWouldDoubleCount() {
        Graph g = new Graph(2, new int[]{0}, new int[]{1});
        Degrees.Partial p = Degrees.compute(Degrees.split(g, 1).get(0));
        assertThat(Degrees.merge(2, List.of(p, p)).outDegree()[0]).isEqualTo(2); // faux !
        assertThat(Degrees.merge(2, List.of(p)).outDegree()[0]).isEqualTo(1);
    }

    @Test
    @DisplayName("le résultat partiel est creux : seuls les sommets touchés sont renvoyés")
    void sparsePartial() {
        Graph g = new Graph(1000, new int[]{5}, new int[]{7});
        Degrees.Partial p = Degrees.compute(Degrees.split(g, 1).get(0));
        assertThat(p.vertices()).containsExactly(5, 7);
    }
}
