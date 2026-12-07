package fr.philo.philosopher.chaos;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pilotage des pannes injectées, à chaud :
 * <pre>
 * curl -X POST localhost:8083/chaos -H 'Content-Type: application/json' -d '{"down":true,"delayMs":0,"failRate":0}'
 * curl -X POST localhost:8083/chaos -H 'Content-Type: application/json' -d '{"down":false,"delayMs":500,"failRate":0.3}'
 * </pre>
 */
@RestController
@RequestMapping("/chaos")
@Tag(name = "Injection de pannes", description = "Partie 4 : indisponibilité, lenteur, pertes (seulement si philosopher.chaos.enabled=true)")
@ConditionalOnProperty(name = "philosopher.chaos.enabled", havingValue = "true")
public class ChaosController {

    private final ChaosFilter filter;

    public ChaosController(ChaosFilter filter) {
        this.filter = filter;
    }

    @Operation(summary = "Pannes actuellement injectées")
    @GetMapping
    public ChaosSettings get() {
        return filter.settings();
    }

    @Operation(summary = "Injecter ou retirer des pannes", description = "Envoyer les réglages à zéro pour revenir à la normale.")
    @PostMapping
    public ChaosSettings set(@RequestBody ChaosSettings settings) {
        filter.apply(settings);
        return settings;
    }
}
