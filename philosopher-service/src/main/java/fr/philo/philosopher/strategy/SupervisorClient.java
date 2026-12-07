package fr.philo.philosopher.strategy;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Client HTTP du superviseur. Le philosophe est ici le CLIENT HTTP, le superviseur le SERVEUR.
 *
 * <p>Les réponses 409 (fourchette déjà prise) ne sont pas des erreurs : on lit simplement le code
 * de statut avec {@code exchange(...)} au lieu de laisser RestClient lever une exception.
 */
public class SupervisorClient {

    private final RestClient client;

    public SupervisorClient(String supervisorUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client = RestClient.builder().baseUrl(supervisorUrl).requestFactory(factory).build();
    }

    /** {@code GET /forks/{fork}} : la fourchette est-elle disponible ? */
    @SuppressWarnings("unchecked")
    public boolean isAvailable(int fork) {
        Map<String, Object> view = client.get().uri("/forks/{fork}", fork).retrieve().body(Map.class);
        return view != null && Boolean.TRUE.equals(view.get("available"));
    }

    /** {@code POST /forks/{fork}/take} : vrai si accordée (200), faux si refusée (409). */
    public boolean take(int fork, int philosopher) {
        return client.post().uri("/forks/{fork}/take?philosopher={p}", fork, philosopher)
                .exchange((request, response) -> response.getStatusCode().value() == 200);
    }

    /** {@code POST /forks/{fork}/release}. */
    public boolean release(int fork, int philosopher) {
        return client.post().uri("/forks/{fork}/release?philosopher={p}", fork, philosopher)
                .exchange((request, response) -> response.getStatusCode().value() == 200);
    }

    /** Corps JSON des demandes groupées (parties 3.1 / 3.2). */
    public record ForkRequest(int philosopher, List<Integer> forks) {
    }

    /** {@code POST /forks/acquire} : vrai si TOUTES les fourchettes sont accordées (200). */
    public boolean acquireAll(int philosopher, List<Integer> forks) {
        return client.post().uri("/forks/acquire")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ForkRequest(philosopher, forks))
                .exchange((request, response) -> response.getStatusCode().value() == 200);
    }

    /** {@code POST /forks/release} : rend toutes les fourchettes. */
    public boolean releaseAll(int philosopher, List<Integer> forks) {
        return client.post().uri("/forks/release")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ForkRequest(philosopher, forks))
                .exchange((request, response) -> response.getStatusCode().value() == 200);
    }
}
