package fr.philo.graph;

import java.util.ArrayList;
import java.util.List;

/**
 * Calcul des degrés (partie 5, calcul n° 1).
 *
 * <h2>Stratégie de partitionnement : par ARCS</h2>
 * Le Master découpe la liste des arcs en blocs contigus de même taille ; chaque bloc est une tâche.
 * Un Worker reçoit les arcs de son bloc et compte, pour chaque arc (u → v), +1 au degré sortant
 * de u et +1 au degré entrant de v. Le Master ADDITIONNE les résultats partiels.
 *
 * <h2>Pourquoi pas de double comptage ?</h2>
 * Chaque arc appartient à EXACTEMENT un bloc : il est compté une seule fois, même si u et v
 * "appartiennent" à des Workers différents. Et le Master n'additionne qu'UN résultat par tâche
 * (identifiant de tâche) : un résultat en double (tâche relancée après un retard) est ignoré.
 */
public final class Degrees {

    private Degrees() {
    }

    /** Une tâche : un bloc d'arcs d'un graphe à n sommets. */
    public record Chunk(int taskId, int n, int[] src, int[] dst) {
    }

    /**
     * Résultat partiel d'une tâche, sous forme creuse : seuls les sommets rencontrés sont listés
     * (moins de données à renvoyer au Master qu'un tableau de taille n).
     */
    public record Partial(int taskId, int[] vertices, int[] outDegree, int[] inDegree) {
    }

    /** Résultat complet. */
    public record Result(int[] outDegree, int[] inDegree) {
        public int degree(int v) {
            return outDegree[v] + inDegree[v];
        }
    }

    /** Découpe les arcs en {@code tasks} blocs contigus (les derniers peuvent être plus petits). */
    public static List<Chunk> split(Graph graph, int tasks) {
        int m = graph.edgeCount();
        int size = Math.max(1, (m + tasks - 1) / tasks);
        List<Chunk> chunks = new ArrayList<>();
        int id = 0;
        for (int from = 0; from < m; from += size) {
            int[][] edges = graph.edges(from, Math.min(m, from + size));
            chunks.add(new Chunk(id++, graph.vertexCount(), edges[0], edges[1]));
        }
        return chunks;
    }

    /** Travail d'un Worker : degrés partiels des sommets touchés par son bloc. */
    public static Partial compute(Chunk chunk) {
        int[] out = new int[chunk.n()];
        int[] in = new int[chunk.n()];
        for (int i = 0; i < chunk.src().length; i++) {
            out[chunk.src()[i]]++;
            in[chunk.dst()[i]]++;
        }
        int touched = 0;
        for (int v = 0; v < chunk.n(); v++) {
            if (out[v] != 0 || in[v] != 0) {
                touched++;
            }
        }
        int[] vertices = new int[touched];
        int[] outSparse = new int[touched];
        int[] inSparse = new int[touched];
        int i = 0;
        for (int v = 0; v < chunk.n(); v++) {
            if (out[v] != 0 || in[v] != 0) {
                vertices[i] = v;
                outSparse[i] = out[v];
                inSparse[i] = in[v];
                i++;
            }
        }
        return new Partial(chunk.taskId(), vertices, outSparse, inSparse);
    }

    /** Travail du Master : additionne UN résultat partiel par tâche. */
    public static Result merge(int n, Iterable<Partial> partials) {
        int[] out = new int[n];
        int[] in = new int[n];
        for (Partial p : partials) {
            for (int i = 0; i < p.vertices().length; i++) {
                out[p.vertices()[i]] += p.outDegree()[i];
                in[p.vertices()[i]] += p.inDegree()[i];
            }
        }
        return new Result(out, in);
    }

    /** Référence séquentielle (un seul processeur), pour vérifier et pour mesurer l'accélération. */
    public static Result sequential(Graph graph) {
        int[] out = new int[graph.vertexCount()];
        int[] in = new int[graph.vertexCount()];
        for (int i = 0; i < graph.edgeCount(); i++) {
            out[graph.source(i)]++;
            in[graph.target(i)]++;
        }
        return new Result(out, in);
    }
}
