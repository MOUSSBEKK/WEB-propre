package fr.philo.monitor.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import fr.philo.common.PhilosopherEvent;
import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.RecordedEvent;
import fr.philo.monitor.service.MonitorService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * API REST du moniteur.
 * <ul>
 *   <li>{@code POST /api/events} : un philosophe signale un événement (corps JSON) ;</li>
 *   <li>{@code GET /api/state} : vue d'ensemble (utilisée par le tableau de bord) ;</li>
 *   <li>{@code GET /api/events?philosopher=2&limit=50} : historique reconstruit ;</li>
 *   <li>{@code DELETE /api/events} : remise à zéro.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Moniteur", description = "Événements des philosophes, état reconstruit et anomalies (partie 1)")
public class EventController {

    private final MonitorService monitor;

    public EventController(MonitorService monitor) {
        this.monitor = monitor;
    }

    /** 202 Accepted : l'événement est pris en compte, il n'y a rien à renvoyer. */
    @Operation(summary = "Enregistrer un événement",
            description = "Appelé par les philosophes (ou par Kafka en partie 6). Exemple de corps : "
                    + "{\"philosopherId\":0,\"type\":\"HUNGRY\",\"lamport\":1,\"timestamp\":0,\"forks\":[],\"strategy\":\"manuel\"}")
    @ApiResponse(responseCode = "202", description = "Événement pris en compte")
    @PostMapping("/events")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void receive(@RequestBody PhilosopherEvent event) {
        monitor.record(event);
    }

    @Operation(summary = "Vue d'ensemble", description = "Repas, attentes, mangeurs simultanés, indice d'équité de Jain, anomalies, interblocage suspecté.")
    @GetMapping("/state")
    public MonitorSnapshot state() {
        return monitor.snapshot();
    }

    @Operation(summary = "Historique reconstruit", description = "Trié par horloge de Lamport ; sans philosophe : ordre total (Lamport, identifiant).")
    @GetMapping("/events")
    public List<RecordedEvent> history(@Parameter(description = "Identifiant du philosophe (vide = tous)")
                                       @RequestParam(required = false) Integer philosopher,
                                       @Parameter(description = "Nombre maximal d'événements (les plus récents)")
                                       @RequestParam(defaultValue = "100") int limit) {
        return monitor.history(philosopher, limit);
    }

    @Operation(summary = "Remettre le moniteur à zéro")
    @DeleteMapping("/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset() {
        monitor.reset();
    }
}
