package fr.philo.philosopher.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Autorise les appels venant d'une page web servie par un AUTRE port de la machine locale.
 *
 * <p>Pourquoi : la page Swagger centrale est servie par le moniteur ({@code localhost:8080}). Quand on y
 * choisit un philosophe, le navigateur appelle son port (8081 à 8085) : c'est une autre <b>origine</b>
 * (le port fait partie de l'origine). Sans en-têtes CORS, le navigateur bloque la réponse.
 *
 * <p>Seules les origines locales sont autorisées par défaut ({@code api.cors.allowed-origin-patterns}).
 * CORS ne protège pas l'API (elle n'est pas authentifiée, voir les limites du rapport) : il dit seulement
 * au navigateur quelles pages ont le droit de lire les réponses.
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final String[] allowedOriginPatterns;

    public CorsConfig(@Value("${api.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}")
                      String[] allowedOriginPatterns) {
        this.allowedOriginPatterns = allowedOriginPatterns;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns(allowedOriginPatterns)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS");
    }
}
