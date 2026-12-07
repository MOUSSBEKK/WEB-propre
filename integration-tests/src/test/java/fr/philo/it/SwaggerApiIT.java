package fr.philo.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.philo.supervisor.SupervisorApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Documentation de l'API (springdoc / Swagger) : chaque service publie sa spécification OpenAPI, le
 * moniteur sert la page centrale qui les regroupe, et les services acceptent les appels venant d'une
 * page servie par un autre port local (CORS).
 */
class SwaggerApiIT {

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("Swagger : spécifications des 3 services, page centrale, CORS limité aux origines locales")
    void everyServicePublishesItsApi() throws Exception {
        try (TestCluster cluster = new TestCluster()) {
            ConfigurableApplicationContext monitor = cluster.startMonitor();
            ConfigurableApplicationContext supervisor = cluster.start(SupervisorApplication.class,
                    SupervisorApplication.CONFIG_NAME, "supervisor.mode=locked");
            ConfigurableApplicationContext philosopher = cluster.startPhilosopher(0, 5, "spoiled",
                    Map.of("philosopher.auto-start", "false", "philosopher.chaos.enabled", "true"));

            // Chaque service décrit ses propres routes, et l'adresse du serveur est la sienne.
            JsonNode monitorApi = api(TestCluster.url(monitor));
            assertThat(fieldNames(monitorApi.get("paths"))).contains("/api/events", "/api/state", "/actuator/health");
            assertThat(monitorApi.at("/servers/0/url").asText()).isEqualTo(TestCluster.url(monitor));

            JsonNode supervisorApi = api(TestCluster.url(supervisor));
            assertThat(fieldNames(supervisorApi.get("paths"))).contains("/forks", "/forks/{fork}/take",
                    "/forks/acquire", "/forks/release", "/forks/reset");
            assertThat(supervisorApi.at("/info/description").asText()).contains("locked");

            JsonNode philosopherApi = api(TestCluster.url(philosopher));
            assertThat(fieldNames(philosopherApi.get("paths"))).contains("/api/status", "/api/start", "/api/stop",
                    "/chaos", "/master/degree", "/master/reachability", "/worker/degree");
            // Stratégie "spoiled" : pas de contrôleur du protocole par jetons, donc pas de route /protocol.
            assertThat(fieldNames(philosopherApi.get("paths"))).noneMatch(p -> p.startsWith("/protocol"));
            assertThat(philosopherApi.at("/info/title").asText()).isEqualTo("Philosophe P0 — port 8081");

            // La page centrale du moniteur liste le moniteur, le superviseur et les cinq philosophes.
            HttpResponse<String> config = get(TestCluster.url(monitor) + "/v3/api-docs/swagger-config", Map.of());
            assertThat(json.readTree(config.body()).get("urls")).hasSize(7);
            assertThat(get(TestCluster.url(monitor) + "/swagger-ui/index.html", Map.of()).statusCode()).isEqualTo(200);

            // CORS : une page locale sur un autre port peut lire la réponse ; une origine extérieure est refusée.
            HttpResponse<String> local = get(TestCluster.url(philosopher) + "/api/status",
                    Map.of("Origin", "http://localhost:8080"));
            assertThat(local.statusCode()).isEqualTo(200);
            assertThat(local.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:8080");
            assertThat(get(TestCluster.url(supervisor) + "/forks", Map.of("Origin", "http://exemple.org"))
                    .statusCode()).isEqualTo(403);
        }
    }

    private JsonNode api(String baseUrl) throws Exception {
        HttpResponse<String> response = get(baseUrl + "/v3/api-docs", Map.of());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpResponse<String> get(String url, Map<String, String> headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).GET();
        headers.forEach(request::header);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
