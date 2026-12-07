package fr.philo.philosopher.graph;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import fr.philo.graph.Graph;
import fr.philo.philosopher.config.PhilosopherProperties;
import fr.philo.philosopher.graph.GraphMessages.DegreeReport;
import fr.philo.philosopher.graph.GraphMessages.ReachabilityReport;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Partie 5 — le philosophe auquel on adresse ces requêtes devient le <b>Master</b> ; les autres
 * philosophes (liste {@code philosopher.peers}) sont ses <b>Workers</b>. Le "Big Graph" est généré
 * aléatoirement par le Master à partir d'une graine, donc reproductible.
 *
 * <pre>
 * curl -X POST "localhost:8081/master/degree?vertices=100000&amp;edges=1000000&amp;tasks=8"
 * curl -X POST "localhost:8081/master/reachability?vertices=100000&amp;edges=300000&amp;source=0&amp;target=99999"
 * </pre>
 */
@RestController
@RequestMapping("/master")
@Tag(name = "Master", description = "Partie 5 : ce philosophe devient Master et répartit le calcul entre les autres (Workers)")
public class MasterController {

    private final MasterService master;
    private final PhilosopherProperties props;

    public MasterController(MasterService master, PhilosopherProperties props) {
        this.master = master;
        this.props = props;
    }

    @Operation(summary = "Degré de chaque sommet, calculé en distribué",
            description = "Le graphe est généré à partir de la graine (reproductible). Exemple : vertices=1000, edges=10000.")
    @ApiResponse(responseCode = "200", description = "Résultat, durées, réattributions, vérification séquentielle")
    @ApiResponse(responseCode = "400", description = "Paramètres invalides, ou échec après le nombre maximal de tentatives")
    @PostMapping("/degree")
    public DegreeReport degree(@Parameter(description = "Nombre de sommets", example = "1000") @RequestParam int vertices,
                               @Parameter(description = "Nombre d'arcs", example = "10000") @RequestParam int edges,
                               @RequestParam(defaultValue = "42") long seed,
                               @Parameter(description = "Nombre de tâches (0 = 2 par Worker)") @RequestParam(defaultValue = "0") int tasks,
                               @RequestParam(defaultValue = "0") int workers,
                               @RequestParam(defaultValue = "true") boolean verify) {
        List<String> chosen = workers(workers);
        Graph graph = Graph.random(vertices, edges, seed);
        int taskCount = tasks > 0 ? tasks : 2 * chosen.size();
        return master.degrees(graph, chosen, taskCount, timeout(), props.getGraph().getMaxAttempts(), verify);
    }

    @Operation(summary = "Existe-t-il un chemin de source à target ?",
            description = "Parcours en largeur distribué, niveau par niveau. Exemple : vertices=1000, edges=5000, source=0, target=999.")
    @ApiResponse(responseCode = "200", description = "Accessible ou non, distance, niveaux, vérification séquentielle")
    @ApiResponse(responseCode = "400", description = "Paramètres invalides, ou échec après le nombre maximal de tentatives")
    @PostMapping("/reachability")
    public ReachabilityReport reachability(@Parameter(example = "1000") @RequestParam int vertices,
                                           @Parameter(example = "5000") @RequestParam int edges,
                                           @Parameter(example = "0") @RequestParam int source,
                                           @Parameter(example = "999") @RequestParam int target,
                                           @RequestParam(defaultValue = "42") long seed,
                                           @RequestParam(defaultValue = "0") int workers,
                                           @RequestParam(defaultValue = "true") boolean verify) {
        Graph graph = Graph.random(vertices, edges, seed);
        return master.reachability(graph, source, target, workers(workers), timeout(),
                props.getGraph().getMaxAttempts(), verify);
    }

    /** Les Workers : tous les autres philosophes (ou les {@code count} premiers). */
    private List<String> workers(int count) {
        List<String> others = new ArrayList<>(props.resolvePeerUrls());
        others.remove(props.getId()); // retire sa propre URL (indice de la liste = identifiant)
        return count > 0 && count < others.size() ? others.subList(0, count) : others;
    }

    private Duration timeout() {
        return Duration.ofMillis(props.getGraph().getTaskTimeoutMs());
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> error(RuntimeException e) {
        return Map.of("erreur", String.valueOf(e.getMessage()));
    }
}
