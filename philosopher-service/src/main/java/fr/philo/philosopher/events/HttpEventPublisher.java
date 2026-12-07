package fr.philo.philosopher.events;

import fr.philo.common.PhilosopherEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Envoie les événements au moniteur par HTTP : {@code POST <monitor>/api/events}.
 *
 * <p>Choix de conception :
 * <ul>
 *   <li><b>Asynchrone</b> : l'envoi se fait dans un thread dédié, pour qu'un moniteur lent ou
 *       arrêté ne bloque jamais le philosophe (le moniteur n'est qu'un observateur).</li>
 *   <li><b>Un seul thread</b> d'envoi : les événements d'un même philosophe partent dans l'ordre.</li>
 *   <li><b>Timeouts</b> courts : sans timeout, un serveur qui ne répond pas bloquerait le thread
 *       indéfiniment (scénario "service lent" du TP Resilience4j).</li>
 *   <li>En cas d'échec, l'événement est perdu (journalisé). Le moniteur le verra comme un "trou".
 *       La partie 6 remplacera ce transport par Kafka, qui conserve les messages.</li>
 * </ul>
 */
public class HttpEventPublisher implements EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(HttpEventPublisher.class);

    private final RestClient client;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "envoi-evenements");
        t.setDaemon(true);
        return t;
    });

    public HttpEventPublisher(String monitorUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.client = RestClient.builder()
                .baseUrl(monitorUrl)
                .requestFactory(factory)
                .build();
    }

    @Override
    public void publish(PhilosopherEvent event) {
        sender.submit(() -> send(event));
    }

    private void send(PhilosopherEvent event) {
        try {
            client.post()
                    .uri("/api/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(event)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            log.warn("Événement {} non transmis au moniteur : {}", event.type(), e.getMessage());
        }
    }

    @Override
    public void close() {
        sender.shutdown();
        try {
            sender.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
