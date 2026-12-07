package fr.philo.philosopher.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Documentation de l'API d'un philosophe (springdoc / OpenAPI) : spécification sur {@code /v3/api-docs},
 * page de test sur {@code /swagger-ui.html}.
 *
 * <p>springdoc ne documente que les contrôleurs <b>réellement présents</b> : {@code /protocol/*} n'existe
 * qu'avec la stratégie {@code token}, et {@code /chaos} qu'avec {@code philosopher.chaos.enabled=true}.
 * La description le rappelle, avec la stratégie active.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI philosopherOpenApi(PhilosopherProperties props) {
        return new OpenAPI().info(new Info()
                .title("Philosophe P%d — port %d".formatted(props.getId(), 8081 + props.getId()))
                .version("1.0.0")
                .description("""
                        Philosophe n°%d sur %d. Stratégie active : **%s**.

                        Selon la configuration, certaines routes n'apparaissent pas :
                        - `/protocol/*` (partie 3.3) : seulement avec la stratégie `token` ;
                        - `/chaos` (partie 4) : seulement avec `philosopher.chaos.enabled=true`.

                        Le rôle **Master** (`/master/*`) envoie les tâches aux autres philosophes, qui jouent \
                        le rôle **Worker** (`/worker/*`, appelé par le Master, pas à la main).

                        Port indiqué pour Docker Compose et le lancement local par défaut (8081 + identifiant). \
                        [Page centrale de tous les services](http://localhost:8080/swagger-ui.html)
                        """.formatted(props.getId(), props.getCount(), props.getStrategy())));
    }
}
