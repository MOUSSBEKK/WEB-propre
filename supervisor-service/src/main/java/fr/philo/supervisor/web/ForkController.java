package fr.philo.supervisor.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import fr.philo.supervisor.table.ForkTable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.IntStream;

/**
 * API REST du superviseur, fourchette par fourchette (partie 2).
 * <ul>
 *   <li>{@code GET  /forks/{id}} : la fourchette est-elle disponible ?</li>
 *   <li>{@code POST /forks/{id}/take?philosopher=p} : 200 si accordée, 409 Conflict sinon ;</li>
 *   <li>{@code POST /forks/{id}/release?philosopher=p} : restitution ;</li>
 *   <li>{@code GET  /forks} : état complet et violations détectées par l'auditeur.</li>
 * </ul>
 *
 * <p>Prendre une fourchette MODIFIE l'état : c'est un {@code POST}, pas un {@code GET}
 * (le sujet écrit {@code GET /fork/1}, mais GET doit rester sans effet de bord).
 *
 * <p>Ce contrôleur est un singleton : Tomcat l'appelle depuis plusieurs threads à la fois.
 */
@RestController
@RequestMapping("/forks")
@Tag(name = "Fourchettes", description = "Table des fourchettes gérée par le superviseur (parties 2, 3.1, 3.2)")
public class ForkController {

    private final ForkTable table;

    public ForkController(ForkTable table) {
        this.table = table;
    }

    public record ForkView(int fork, boolean available, int owner) {
    }

    public record Decision(int fork, int philosopher, boolean granted) {
    }

    public record TableView(String mode, List<Integer> owners, List<String> waiting, int violations,
                            List<String> lastViolations) {
    }

    @Operation(summary = "État de la table", description = "Propriétaire de chaque fourchette (-1 = libre), file d'attente (mode locked), violations détectées par l'auditeur.")
    @GetMapping
    public TableView table() {
        List<Integer> owners = IntStream.range(0, table.size()).map(table::owner).boxed().toList();
        List<String> violations = table.audit().violations();
        return new TableView(table.mode(), owners, table.waitingQueue(), violations.size(),
                violations.subList(Math.max(0, violations.size() - 10), violations.size()));
    }

    @Operation(summary = "Une fourchette est-elle libre ?", description = "Partie 2. Attention : la réponse peut être périmée dès qu'elle est envoyée (TOCTOU).")
    @GetMapping("/{fork}")
    public ForkView fork(@PathVariable int fork) {
        return new ForkView(fork, table.isAvailable(fork), table.owner(fork));
    }

    @Operation(summary = "Prendre une fourchette", description = "Partie 2, une fourchette à la fois.")
    @ApiResponse(responseCode = "200", description = "Accordée")
    @ApiResponse(responseCode = "409", description = "Déjà prise")
    @ApiResponse(responseCode = "400", description = "Fourchette inexistante, ou pas la sienne (mode locked)")
    @PostMapping("/{fork}/take")
    public ResponseEntity<Decision> take(@PathVariable int fork, @RequestParam int philosopher) {
        boolean granted = table.take(fork, philosopher);
        return ResponseEntity.status(granted ? HttpStatus.OK : HttpStatus.CONFLICT)
                .body(new Decision(fork, philosopher, granted));
    }

    @Operation(summary = "Rendre une fourchette")
    @ApiResponse(responseCode = "200", description = "Restitution acceptée")
    @ApiResponse(responseCode = "403", description = "Refusée : le demandeur n'est pas propriétaire (mode locked)")
    @PostMapping("/{fork}/release")
    public ResponseEntity<Decision> release(@PathVariable int fork, @RequestParam int philosopher) {
        boolean accepted = table.release(fork, philosopher);
        return ResponseEntity.status(accepted ? HttpStatus.OK : HttpStatus.FORBIDDEN)
                .body(new Decision(fork, philosopher, accepted));
    }

    /** Corps JSON des demandes groupées : {@code {"philosopher": 2, "forks": [2, 3]}}. */
    public record ForkRequest(int philosopher, List<Integer> forks) {
    }

    public record GroupDecision(int philosopher, List<Integer> forks, boolean granted) {
    }

    /**
     * Parties 3.1 / 3.2 : {@code POST /forks/acquire} — les deux fourchettes d'un coup.
     * 200 si toutes sont réservées, 409 sinon (le philosophe réessaiera plus tard).
     */
    @Operation(summary = "Prendre ses deux fourchettes d'un coup",
            description = "Parties 3.1 et 3.2, tout ou rien. Exemple de corps : {\"philosopher\": 2, \"forks\": [2, 3]}")
    @ApiResponse(responseCode = "200", description = "Toutes réservées")
    @ApiResponse(responseCode = "409", description = "Au moins une est prise, ou une demande plus ancienne attend (mode équitable)")
    @PostMapping("/acquire")
    public ResponseEntity<GroupDecision> acquire(@RequestBody ForkRequest request) {
        boolean granted = table.acquireAll(request.philosopher(), request.forks());
        return ResponseEntity.status(granted ? HttpStatus.OK : HttpStatus.CONFLICT)
                .body(new GroupDecision(request.philosopher(), request.forks(), granted));
    }

    /** {@code POST /forks/release} — rend les fourchettes d'un coup (403 si refusé). */
    @Operation(summary = "Rendre ses fourchettes d'un coup", description = "Exemple de corps : {\"philosopher\": 2, \"forks\": [2, 3]}")
    @ApiResponse(responseCode = "200", description = "Restitution acceptée")
    @ApiResponse(responseCode = "403", description = "Refusée : le demandeur n'est pas propriétaire (mode locked)")
    @PostMapping("/release")
    public ResponseEntity<GroupDecision> releaseAll(@RequestBody ForkRequest request) {
        boolean accepted = table.releaseAll(request.philosopher(), request.forks());
        return ResponseEntity.status(accepted ? HttpStatus.OK : HttpStatus.FORBIDDEN)
                .body(new GroupDecision(request.philosopher(), request.forks(), accepted));
    }

    @Operation(summary = "Libérer toutes les fourchettes et vider l'audit")
    @PostMapping("/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset() {
        table.reset();
    }
}
