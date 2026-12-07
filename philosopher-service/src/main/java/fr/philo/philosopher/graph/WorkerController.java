package fr.philo.philosopher.graph;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import fr.philo.graph.Degrees;
import fr.philo.graph.Reachability;
import fr.philo.philosopher.graph.GraphMessages.ExpandResult;
import fr.philo.philosopher.graph.GraphMessages.ExpandTask;
import fr.philo.philosopher.graph.GraphMessages.PartitionLoad;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Partie 5 — le rôle de <b>Worker</b>. Tout philosophe peut l'être : il calcule sur ce qu'on lui envoie.
 * <ul>
 *   <li>{@code POST /worker/degree} : degrés partiels d'un bloc d'arcs. Sans état : une tâche
 *       relancée ailleurs donne exactement le même résultat (idempotent).</li>
 *   <li>{@code POST /worker/bfs/partition} : mémorise une partition du graphe pour un calcul donné.</li>
 *   <li>{@code POST /worker/bfs/expand} : successeurs des sommets de frontière d'une partition.</li>
 *   <li>{@code DELETE /worker/jobs/{jobId}} : oublie les partitions d'un calcul terminé.</li>
 * </ul>
 */
@RestController
@RequestMapping("/worker")
@Tag(name = "Worker", description = "Partie 5 : tâches envoyées par le Master (appelées par le Master, pas à la main)")
public class WorkerController {

    /** Partitions chargées : "jobId:numéro" → partition. Un Worker peut en héberger plusieurs. */
    private final Map<String, Reachability.Partition> partitions = new ConcurrentHashMap<>();

    @Operation(summary = "Calculer les degrés partiels d'un bloc d'arcs")
    @PostMapping("/degree")
    public Degrees.Partial degree(@RequestBody Degrees.Chunk chunk) {
        return Degrees.compute(chunk);
    }

    @Operation(summary = "Recevoir une partition du graphe")
    @PostMapping("/bfs/partition")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void load(@RequestBody PartitionLoad load) {
        partitions.put(key(load.jobId(), load.partition().index()), load.partition());
    }

    @Operation(summary = "Étendre la frontière du parcours sur sa partition")
    @PostMapping("/bfs/expand")
    public ExpandResult expand(@RequestBody ExpandTask task) {
        Reachability.Partition partition = partitions.get(key(task.jobId(), task.partition()));
        if (partition == null) {
            throw new IllegalStateException("Partition " + task.partition() + " du calcul " + task.jobId() + " inconnue ici");
        }
        return new ExpandResult(partition.expand(task.frontier()));
    }

    @Operation(summary = "Oublier les partitions d'un calcul terminé")
    @DeleteMapping("/jobs/{jobId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void forget(@PathVariable String jobId) {
        partitions.keySet().removeIf(k -> k.startsWith(jobId + ":"));
    }

    private static String key(String jobId, int partition) {
        return jobId + ":" + partition;
    }
}
