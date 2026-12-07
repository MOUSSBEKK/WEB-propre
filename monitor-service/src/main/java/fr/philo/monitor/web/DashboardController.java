package fr.philo.monitor.web;

import io.swagger.v3.oas.annotations.Hidden;
import fr.philo.monitor.MonitorProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Tableau de bord : un {@code @Controller} (et non {@code @RestController}) qui renvoie un NOM DE VUE,
 * résolu par Thymeleaf en {@code templates/dashboard.html} (comme dans les TP Spring Boot).
 * La page se met ensuite à jour toute seule en interrogeant {@code GET /api/state} chaque seconde.
 */
@Controller
@Hidden // page HTML, pas une route d'API : le lien est dans l'en-tête de la page Swagger
public class DashboardController {

    private final MonitorProperties props;

    public DashboardController(MonitorProperties props) {
        this.props = props;
    }

    @GetMapping("/")
    public String dashboard(Model model) {
        model.addAttribute("longWaitMs", props.getLongWaitMs());
        return "dashboard";
    }
}
