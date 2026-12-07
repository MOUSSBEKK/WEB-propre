package fr.philo.supervisor.web;

import fr.philo.supervisor.SupervisorProperties;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Documentation de l'API du superviseur (springdoc / OpenAPI) : spécification sur {@code /v3/api-docs},
 * page de test sur {@code /swagger-ui.html}. La page centrale qui regroupe tous les services est celle
 * du moniteur.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI supervisorOpenApi(SupervisorProperties props) {
        return new OpenAPI().info(new Info()
                .title("Superviseur — port 8090")
                .version("1.0.0")
                .description("""
                        Superviseur central des fourchettes (parties 2, 3.1 et 3.2). \
                        Mode actif : **%s** (`naive` sans verrou, `locked` avec verrou). \
                        %d fourchettes, numérotées de 0 à %d.

                        Codes de réponse : **200** accordé, **409** refusé (fourchette prise, réessayer plus tard), \
                        **403** restitution par un non-propriétaire (mode `locked`), **400** fourchette inexistante \
                        ou qui n'est pas la sienne.

                        [Page centrale de tous les services](http://localhost:8080/swagger-ui.html)
                        """.formatted(props.getMode(), props.getForks(), props.getForks() - 1)));
    }
}
