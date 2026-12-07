package fr.philo.philosopher.graph;

import fr.philo.graph.Degrees;
import fr.philo.graph.Graph;
import fr.philo.graph.Reachability;
import fr.philo.philosopher.graph.GraphMessages.DegreeReport;
import fr.philo.philosopher.graph.GraphMessages.ReachabilityReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Partie 5 — le rôle de <b>Master</b> : il découpe, distribue, surveille, relance et agrège.
 *
 * <h2>Pannes et retards des Workers</h2>
 * <ul>
 *   <li>Chaque tâche a un <b>délai</b>. Si le Worker ne répond pas à temps, ou échoue, la tâche est
 *       <b>réattribuée</b> à un autre Worker (exécution spéculative, comme dans MapReduce).</li>
 *   <li>Le Worker en retard peut quand même finir par répondre : son résultat est enregistré
 *       par {@code putIfAbsent(identifiant de tâche, …)}. Le PREMIER résultat gagne, les suivants
 *       sont ignorés et comptés. Chaque tâche est donc additionnée UNE seule fois : la correction
 *       du résultat final ne dépend pas des pannes.</li>
 *   <li>Une tâche sans état (bloc d'arcs, ou expansion d'une frontière) peut être recalculée
 *       n'importe où et donne le même résultat : c'est ce qui rend la relance sûre.</li>
 * </ul>
 */
public class MasterService implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MasterService.class);

    private final WorkerClient client;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "master-appel-worker");
        t.setDaemon(true);
        return t;
    });

    public MasterService(WorkerClient client) {
        this.client = client;
    }

    // ================================================================== degrés

    /** État partagé d'un calcul de degrés en cours. */
    private static final class DegreeJob {
        final List<String> workers;
        final long timeoutMs;
        final int maxAttempts;
        final Map<Integer, Degrees.Partial> results = new ConcurrentHashMap<>();
        final Map<String, Integer> tasksPerWorker = new ConcurrentHashMap<>();
        final AtomicInteger reassignments = new AtomicInteger();
        final AtomicInteger duplicates = new AtomicInteger();

        DegreeJob(List<String> workers, Duration timeout, int maxAttempts) {
            this.workers = workers;
            this.timeoutMs = timeout.toMillis();
            this.maxAttempts = maxAttempts;
        }
    }

    private volatile DegreeJob lastDegreeJob;

    /** Nombre de résultats tardifs ignorés pour le dernier calcul (ils peuvent arriver après la fin). */
    public int lastJobDuplicates() {
        DegreeJob job = lastDegreeJob;
        return job == null ? 0 : job.duplicates.get();
    }

    public DegreeReport degrees(Graph graph, List<String> workers, int tasks, Duration timeout, int maxAttempts,
                                boolean verify) {
        requireWorkers(workers);
        DegreeJob job = new DegreeJob(List.copyOf(workers), timeout, maxAttempts);
        lastDegreeJob = job;

        long start = System.nanoTime();
        List<Degrees.Chunk> chunks = Degrees.split(graph, tasks);
        CompletableFuture<?>[] all = chunks.stream().map(c -> runTask(job, c, 0)).toArray(CompletableFuture[]::new);
        join(CompletableFuture.allOf(all));
        // Exactement un résultat par tâche : pas de double comptage.
        Degrees.Result result = Degrees.merge(graph.vertexCount(), new ArrayList<>(job.results.values()));
        long durationMs = (System.nanoTime() - start) / 1_000_000;

        long seqStart = System.nanoTime();
        Degrees.Result reference = Degrees.sequential(graph);
        long sequentialMs = (System.nanoTime() - seqStart) / 1_000_000;
        Boolean verified = verify
                ? Arrays.equals(result.outDegree(), reference.outDegree()) && Arrays.equals(result.inDegree(), reference.inDegree())
                : null;

        int best = 0;
        for (int v = 1; v < graph.vertexCount(); v++) {
            if (result.degree(v) > result.degree(best)) {
                best = v;
            }
        }
        return new DegreeReport(graph.vertexCount(), graph.edgeCount(), chunks.size(), workers.size(), durationMs,
                sequentialMs, job.reassignments.get(), job.duplicates.get(), verified, best,
                graph.vertexCount() == 0 ? 0 : result.degree(best), new TreeMap<>(job.tasksPerWorker));
    }

    private CompletableFuture<Void> runTask(DegreeJob job, Degrees.Chunk chunk, int attempt) {
        String worker = job.workers.get((chunk.taskId() + attempt) % job.workers.size());
        CompletableFuture<Degrees.Partial> call = CompletableFuture
                .supplyAsync(() -> client.degree(worker, chunk), executor)
                .thenApply(partial -> {
                    // Même un résultat qui arrive en retard passe ici : le premier gagne.
                    if (job.results.putIfAbsent(chunk.taskId(), partial) == null) {
                        job.tasksPerWorker.merge(worker, 1, Integer::sum);
                    } else {
                        job.duplicates.incrementAndGet();
                    }
                    return partial;
                });
        return call.copy()
                .orTimeout(job.timeoutMs, TimeUnit.MILLISECONDS)
                .<Void>thenApply(p -> null)
                .exceptionallyCompose(error -> {
                    if (job.results.containsKey(chunk.taskId())) {
                        return CompletableFuture.completedFuture(null);
                    }
                    if (attempt + 1 >= job.maxAttempts) {
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "Tâche " + chunk.taskId() + " impossible après " + job.maxAttempts + " tentatives", error));
                    }
                    job.reassignments.incrementAndGet();
                    log.warn("Tâche {} : le Worker {} n'a pas répondu ({}), réattribution",
                            chunk.taskId(), worker, rootMessage(error));
                    return runTask(job, chunk, attempt + 1);
                });
    }

    // ================================================================== accessibilité

    public ReachabilityReport reachability(Graph graph, int source, int target, List<String> workers,
                                           Duration timeout, int maxAttempts, boolean verify) {
        requireWorkers(workers);
        if (source < 0 || source >= graph.vertexCount() || target < 0 || target >= graph.vertexCount()) {
            throw new IllegalArgumentException("Sommets source/cible hors du graphe");
        }
        String jobId = UUID.randomUUID().toString();
        int partitionCount = workers.size();
        Reachability.Partition[] partitions = new Reachability.Partition[partitionCount];
        String[] holder = new String[partitionCount];
        AtomicInteger reassignments = new AtomicInteger();

        long start = System.nanoTime();
        // 1. Distribution des partitions (le Master garde le graphe complet pour pouvoir relancer).
        List<CompletableFuture<Void>> loads = new ArrayList<>();
        for (int p = 0; p < partitionCount; p++) {
            partitions[p] = Reachability.partition(graph, p, partitionCount);
            int index = p;
            loads.add(CompletableFuture.runAsync(
                    () -> holder[index] = loadWithFailover(workers, jobId, partitions[index], index, maxAttempts, reassignments),
                    executor));
        }
        join(CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)));

        // 2. BFS synchronisé par niveaux.
        BitSet visited = new BitSet(graph.vertexCount());
        visited.set(source);
        int[] frontier = {source};
        int levels = 0;
        while (frontier.length > 0 && !visited.get(target)) {
            List<List<Integer>> byPartition = new ArrayList<>();
            for (int p = 0; p < partitionCount; p++) {
                byPartition.add(new ArrayList<>());
            }
            for (int v : frontier) {
                byPartition.get(Reachability.partitionOf(v, partitionCount)).add(v);
            }
            List<CompletableFuture<int[]>> expansions = new ArrayList<>();
            for (int p = 0; p < partitionCount; p++) {
                if (!byPartition.get(p).isEmpty()) {
                    int[] mine = byPartition.get(p).stream().mapToInt(Integer::intValue).toArray();
                    expansions.add(expand(workers, jobId, partitions, holder, p, mine, timeout, maxAttempts, 0,
                            reassignments));
                }
            }
            BitSet next = new BitSet(graph.vertexCount());
            for (CompletableFuture<int[]> expansion : expansions) {   // barrière : on attend tout le niveau
                for (int w : join(expansion)) {
                    if (!visited.get(w)) {
                        next.set(w);
                    }
                }
            }
            visited.or(next);
            frontier = next.stream().toArray();
            levels++;
        }
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        for (String worker : holder) {
            CompletableFuture.runAsync(() -> client.forget(worker, jobId), executor); // ménage, sans attendre
        }

        boolean reachable = visited.get(target);
        long seqStart = System.nanoTime();
        Reachability.Result reference = Reachability.sequential(graph, source, target);
        long sequentialMs = (System.nanoTime() - seqStart) / 1_000_000;
        Boolean verified = verify
                ? reference.reachable() == reachable && (!reachable || reference.distance() == levels)
                : null;
        return new ReachabilityReport(source, target, reachable, reachable ? levels : -1, levels,
                visited.cardinality(), partitionCount, workers.size(), durationMs, sequentialMs,
                reassignments.get(), verified);
    }

    /** Charge une partition sur un Worker ; en cas d'échec, essaie les suivants. Renvoie le Worker retenu. */
    private String loadWithFailover(List<String> workers, String jobId, Reachability.Partition partition, int start,
                                    int maxAttempts, AtomicInteger reassignments) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String worker = workers.get((start + attempt) % workers.size());
            try {
                client.load(worker, jobId, partition);
                return worker;
            } catch (RuntimeException e) {
                last = e;
                reassignments.incrementAndGet();
                log.warn("Partition {} : Worker {} injoignable, essai suivant", partition.index(), worker);
            }
        }
        throw new IllegalStateException("Aucun Worker n'a accepté la partition " + partition.index(), last);
    }

    private CompletableFuture<int[]> expand(List<String> workers, String jobId, Reachability.Partition[] partitions,
                                            String[] holder, int p, int[] frontier, Duration timeout,
                                            int maxAttempts, int attempt, AtomicInteger reassignments) {
        String worker = holder[p];
        return CompletableFuture.supplyAsync(() -> client.expand(worker, jobId, p, frontier), executor)
                .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
                .exceptionallyCompose(error -> {
                    if (attempt + 1 >= maxAttempts) {
                        return CompletableFuture.failedFuture(error);
                    }
                    // Le Worker de la partition p ne répond plus : on la recharge AILLEURS puis on relance.
                    // L'expansion est une lecture pure : la relancer ne peut pas fausser le résultat.
                    reassignments.incrementAndGet();
                    int next = (workers.indexOf(worker) + 1) % workers.size();
                    log.warn("Partition {} : Worker {} défaillant ({}), déplacement", p, worker, rootMessage(error));
                    return CompletableFuture.supplyAsync(() -> {
                        holder[p] = loadWithFailover(workers, jobId, partitions[p], next, maxAttempts, reassignments);
                        return holder[p];
                    }, executor).thenCompose(newHolder -> expand(workers, jobId, partitions, holder, p, frontier,
                            timeout, maxAttempts, attempt + 1, reassignments));
                });
    }

    // ================================================================== utilitaires

    private static void requireWorkers(List<String> workers) {
        if (workers == null || workers.isEmpty()) {
            throw new IllegalArgumentException("Aucun Worker disponible (configurer philosopher.peers)");
        }
    }

    private static <T> T join(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException r ? r : e;
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable t = error;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
