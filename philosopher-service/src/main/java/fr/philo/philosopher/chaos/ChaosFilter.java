package fr.philo.philosopher.chaos;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Injection de pannes côté RÉCEPTION, pour les tests de résilience (partie 4).
 *
 * <p>C'est un filtre de servlet (comme dans le cours JEE) : il s'exécute AVANT les contrôleurs,
 * sur les messages entre philosophes ({@code /protocol/**} et {@code /worker/**}). Il peut simuler :
 * <ul>
 *   <li>une <b>indisponibilité</b> (503 systématique) ;</li>
 *   <li>une <b>lenteur</b> (délai avant traitement) ;</li>
 *   <li>une <b>communication instable</b> (une partie des messages refusés).</li>
 * </ul>
 * Il n'existe que si {@code philosopher.chaos.enabled=true} : jamais en fonctionnement normal.
 */
@Component
@ConditionalOnProperty(name = "philosopher.chaos.enabled", havingValue = "true")
public class ChaosFilter extends OncePerRequestFilter {

    private volatile ChaosSettings settings = ChaosSettings.NONE;

    public ChaosSettings settings() {
        return settings;
    }

    public void apply(ChaosSettings newSettings) {
        this.settings = newSettings;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !(path.startsWith("/protocol/") || path.startsWith("/worker/")) || "GET".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ChaosSettings current = settings;
        if (current.down() || ThreadLocalRandom.current().nextDouble() < current.failRate()) {
            response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "panne injectée");
            return;
        }
        if (current.delayMs() > 0) {
            try {
                Thread.sleep(current.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        chain.doFilter(request, response);
    }
}
