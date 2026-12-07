package fr.philo.philosopher.graph;

import fr.philo.graph.Reachability;

import java.util.Map;

/** Messages échangés entre le Master et les Workers (partie 5). */
public final class GraphMessages {

    private GraphMessages() {
    }

    /** Charger une partition du graphe chez un Worker, pour un calcul d'accessibilité donné. */
    public record PartitionLoad(String jobId, Reachability.Partition partition) {
    }

    /** "Donne-moi les successeurs de ces sommets de frontière de ta partition." */
    public record ExpandTask(String jobId, int partition, int[] frontier) {
    }

    public record ExpandResult(int[] successors) {
    }

    /** Compte rendu d'un calcul de degrés distribué. */
    public record DegreeReport(int vertices, int edges, int tasks, int workers, long durationMs, long sequentialMs,
                               int reassignments, int duplicatesIgnored, Boolean verified, int maxDegreeVertex,
                               int maxDegree, Map<String, Integer> tasksPerWorker) {
    }

    /** Compte rendu d'un calcul d'accessibilité distribué. */
    public record ReachabilityReport(int source, int target, boolean reachable, int distance, int levels,
                                     int visited, int partitions, int workers, long durationMs, long sequentialMs,
                                     int reassignments, Boolean verified) {
    }
}
