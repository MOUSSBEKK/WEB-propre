package fr.philo.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;

/**
 * Accessibilité s → t dans un graphe orienté (partie 5, calcul n° 2).
 *
 * <h2>Version distribuée : BFS synchronisé par niveaux (modèle BSP, comme Pregel)</h2>
 * <ul>
 *   <li>Les sommets sont répartis entre P partitions : le sommet v appartient à la partition
 *       {@code v mod P}. Chaque partition reçoit les listes de successeurs de SES sommets.</li>
 *   <li>À chaque niveau, le Master découpe la frontière par partition et demande à chaque Worker
 *       les successeurs de ses sommets de frontière (travail en parallèle).</li>
 *   <li>Le Master fusionne, retire les sommets déjà visités : c'est la nouvelle frontière
 *       (barrière de synchronisation entre deux niveaux).</li>
 *   <li>Arrêt dès que t est visité, ou quand la frontière est vide (t inaccessible).</li>
 * </ul>
 * Le nombre de niveaux est la distance de s à t : peu de niveaux = peu d'allers-retours réseau.
 */
public final class Reachability {

    private Reachability() {
    }

    /** Partition d'un sommet (répartition par hachage, ici un simple modulo). */
    public static int partitionOf(int vertex, int partitions) {
        return vertex % partitions;
    }

    /**
     * Ce qu'un Worker reçoit pour UNE partition : la liste des sommets possédés et leurs successeurs,
     * au format CSR (successeurs du i-ème sommet = targets[offsets[i] .. offsets[i+1][).
     */
    public record Partition(int index, int partitions, int[] vertices, int[] offsets, int[] targets) {

        /** Successeurs (dans le graphe complet) des sommets de frontière appartenant à cette partition. */
        public int[] expand(int[] frontier) {
            List<Integer> result = new ArrayList<>();
            for (int v : frontier) {
                int i = v / partitions; // les sommets possédés sont index, index + P, index + 2P…
                if (i >= vertices.length || vertices[i] != v) {
                    throw new IllegalArgumentException("Le sommet " + v + " n'appartient pas à la partition " + index);
                }
                for (int k = offsets[i]; k < offsets[i + 1]; k++) {
                    result.add(targets[k]);
                }
            }
            return result.stream().mapToInt(Integer::intValue).toArray();
        }
    }

    /** Construit la partition {@code index} parmi {@code partitions}. */
    public static Partition partition(Graph graph, int index, int partitions) {
        List<Integer> owned = new ArrayList<>();
        for (int v = index; v < graph.vertexCount(); v += partitions) {
            owned.add(v);
        }
        int[] vertices = owned.stream().mapToInt(Integer::intValue).toArray();
        int[] offsets = new int[vertices.length + 1];
        List<int[]> lists = new ArrayList<>();
        for (int i = 0; i < vertices.length; i++) {
            int[] succ = graph.successors(vertices[i]);
            lists.add(succ);
            offsets[i + 1] = offsets[i] + succ.length;
        }
        int[] targets = new int[offsets[vertices.length]];
        for (int i = 0; i < vertices.length; i++) {
            System.arraycopy(lists.get(i), 0, targets, offsets[i], lists.get(i).length);
        }
        return new Partition(index, partitions, vertices, offsets, targets);
    }

    /** Résultat : t est-il accessible, à quelle distance, combien de sommets visités. */
    public record Result(boolean reachable, int distance, int visited, int levels) {
    }

    /** Référence séquentielle : BFS classique avec une file. */
    public static Result sequential(Graph graph, int s, int t) {
        BitSet visited = new BitSet(graph.vertexCount());
        int[] distance = new int[graph.vertexCount()];
        Deque<Integer> queue = new ArrayDeque<>();
        visited.set(s);
        queue.add(s);
        while (!queue.isEmpty()) {
            int v = queue.poll();
            if (v == t) {
                return new Result(true, distance[v], visited.cardinality(), distance[v]);
            }
            for (int w : graph.successors(v)) {
                if (!visited.get(w)) {
                    visited.set(w);
                    distance[w] = distance[v] + 1;
                    queue.add(w);
                }
            }
        }
        return new Result(false, -1, visited.cardinality(), -1);
    }
}
