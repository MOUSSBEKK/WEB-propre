package fr.philo.monitor.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Documentation de l'API du moniteur (springdoc / OpenAPI).
 *
 * <p>springdoc lit les contrôleurs au démarrage et produit la spécification OpenAPI sur
 * {@code /v3/api-docs}. Swagger UI ({@code /swagger-ui.html}) l'affiche et permet d'appeler chaque
 * route avec le bouton « Try it out ».
 *
 * <p>La page Swagger du moniteur sert de <b>page centrale</b> : son menu « Select a definition » liste
 * aussi le superviseur et les cinq philosophes (voir {@code springdoc.swagger-ui.urls} dans
 * {@code monitor.yml}). Chaque définition envoie ses requêtes au port de son propre service.
 */
@Configuration
public class OpenApiConfig {

    /** Plan des services, rendu en Markdown cliquable dans l'en-tête de la page Swagger. */
    static final String SERVICE_MAP = """
            ### Tous les services et leurs ports (Docker Compose ou lancement local)
            | Service | Port | Accès direct |
            |---|---|---|
            | Moniteur | 8080 | [tableau de bord](http://localhost:8080/) · [Swagger](http://localhost:8080/swagger-ui.html) · [santé](http://localhost:8080/actuator/health) |
            | Philosophe P0 | 8081 | [statut](http://localhost:8081/api/status) · [Swagger](http://localhost:8081/swagger-ui.html) |
            | Philosophe P1 | 8082 | [statut](http://localhost:8082/api/status) · [Swagger](http://localhost:8082/swagger-ui.html) |
            | Philosophe P2 | 8083 | [statut](http://localhost:8083/api/status) · [Swagger](http://localhost:8083/swagger-ui.html) |
            | Philosophe P3 | 8084 | [statut](http://localhost:8084/api/status) · [Swagger](http://localhost:8084/swagger-ui.html) |
            | Philosophe P4 | 8085 | [statut](http://localhost:8085/api/status) · [Swagger](http://localhost:8085/swagger-ui.html) |
            | Superviseur | 8090 | [fourchettes](http://localhost:8090/forks) · [Swagger](http://localhost:8090/swagger-ui.html) |
            | Prometheus | 9090 | [interface](http://localhost:9090/) (Docker Compose) |
            | Grafana | 3000 | [tableau de bord](http://localhost:3000/) (Docker Compose) |
            | ZooKeeper | 2181 | protocole binaire, pas de page web |
            | Kafka | 9094 | protocole binaire, pas de page web |
            """;

    @Bean
    public OpenAPI monitorOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Moniteur — port 8080")
                .version("1.0.0")
                .description("""
                        Reçoit les événements HUNGRY / EATING / DONE des philosophes, reconstruit l'historique \
                        par horloge de Lamport et détecte les anomalies (désordre, transition invalide, \
                        violation d'exclusion mutuelle).

                        **Changer de service** : menu « Select a definition » en haut à droite. \
                        Chaque définition envoie ses requêtes au port de son service.

                        """ + SERVICE_MAP));
    }
}
