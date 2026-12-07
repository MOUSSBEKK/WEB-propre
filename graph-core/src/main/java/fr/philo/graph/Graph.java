package fr.philo.graph;

import java.util.Arrays;
import java.util.Random;

/**
 * Un graphe ORIENTÉ G = (V, E), avec V = {0, …, n-1} et E stocké comme deux tableaux parallèles :
 * l'arc i va de {@code src[i]} vers {@code dst[i]}.
 *
 * <p>Pour le parcours, on construit à la demande une représentation <b>CSR</b> (Compressed Sparse Row) :
 * les successeurs de v sont {@code targets[offsets[v]] … targets[offsets[v+1]-1]}. C'est compact et
 * rapide, ce qui compte pour un "Big Graph".
 */
public final class Graph {

    private final int n;
    private final int[] src;
    private final int[] dst;
    private int[] offsets;
    private int[] targets;

    public Graph(int n, int[] src, int[] dst) {
        if (src.length != dst.length) {
            throw new IllegalArgumentException("src et dst doivent avoir la même taille");
        }
        for (int i = 0; i < src.length; i++) {
            if (src[i] < 0 || src[i] >= n || dst[i] < 0 || dst[i] >= n) {
                throw new IllegalArgumentException("Arc " + i + " hors de [0, " + n + "[");
            }
        }
        this.n = n;
        this.src = src;
        this.dst = dst;
    }

    /** Graphe aléatoire à n sommets et m arcs, reproductible grâce à la graine. */
    public static Graph random(int n, int m, long seed) {
        Random random = new Random(seed);
        int[] s = new int[m];
        int[] d = new int[m];
        for (int i = 0; i < m; i++) {
            s[i] = random.nextInt(n);
            d[i] = random.nextInt(n);
        }
        return new Graph(n, s, d);
    }

    public int vertexCount() {
        return n;
    }

    public int edgeCount() {
        return src.length;
    }

    public int source(int edge) {
        return src[edge];
    }

    public int target(int edge) {
        return dst[edge];
    }

    /** Copie des arcs d'indices [from, to[ (pour découper le graphe). */
    public int[][] edges(int from, int to) {
        return new int[][]{Arrays.copyOfRange(src, from, to), Arrays.copyOfRange(dst, from, to)};
    }

    /** Successeurs de v (construit la représentation CSR au premier appel). */
    public synchronized int[] successors(int v) {
        if (offsets == null) {
            buildCsr();
        }
        return Arrays.copyOfRange(targets, offsets[v], offsets[v + 1]);
    }

    private void buildCsr() {
        offsets = new int[n + 1];
        for (int s : src) {
            offsets[s + 1]++;
        }
        for (int v = 0; v < n; v++) {
            offsets[v + 1] += offsets[v];
        }
        targets = new int[src.length];
        int[] next = Arrays.copyOf(offsets, n);
        for (int i = 0; i < src.length; i++) {
            targets[next[src[i]]++] = dst[i];
        }
    }
}
