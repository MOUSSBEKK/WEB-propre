package fr.philo.philosopher.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import fr.philo.common.LamportClock;
import fr.philo.philosopher.config.PhilosopherProperties;
import fr.philo.philosopher.core.PhilosopherLoop;
import fr.philo.philosopher.core.PhilosopherState;
import fr.philo.philosopher.strategy.ForkStrategy;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Petite API d'observation et de pilotage d'un philosophe.
 * <ul>
 *   <li>{@code GET /api/status} : état courant ;</li>
 *   <li>{@code POST /api/start} et {@code POST /api/stop} : démarrer ou arrêter la boucle
 *       (pratique pour les démonstrations).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Philosophe", description = "État et pilotage de la boucle penser → faim → manger (partie 1)")
public class StatusController {

    private final PhilosopherProperties props;
    private final PhilosopherLoop loop;
    private final ForkStrategy strategy;
    private final LamportClock clock;

    public StatusController(PhilosopherProperties props, PhilosopherLoop loop, ForkStrategy strategy,
                            LamportClock clock) {
        this.props = props;
        this.loop = loop;
        this.strategy = strategy;
        this.clock = clock;
    }

    public record Status(int id, int count, String strategy, PhilosopherState state, int meals,
                         long lastWaitMs, long lamport) {
    }

    @Operation(summary = "État du philosophe", description = "Identifiant, stratégie, état, nombre de repas, dernière attente, horloge de Lamport.")
    @GetMapping("/status")
    public Status status() {
        return new Status(props.getId(), props.getCount(), strategy.name(), loop.getState(),
                loop.getMeals(), loop.getLastWaitMs(), clock.current());
    }

    @Operation(summary = "Démarrer la boucle du philosophe")
    @PostMapping("/start")
    public Status start() {
        loop.start();
        return status();
    }

    @Operation(summary = "Arrêter la boucle", description = "Une demande de fourchettes en cours est annulée et les fourchettes sont rendues.")
    @PostMapping("/stop")
    public Status stop() {
        loop.stop();
        return status();
    }
}
