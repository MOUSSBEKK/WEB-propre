package fr.philo.philosopher.token;

import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Transport HTTP du protocole par jetons : {@code POST <pair>/protocol/request|token|release}.
 *
 * <h2>Choix de conception</h2>
 * <ul>
 *   <li><b>Un canal par pair</b>, avec son propre thread : un pair mort ou lent ne retarde pas les
 *       messages destinés aux autres. Sur un même canal, l'ordre d'envoi est conservé.</li>
 *   <li><b>Livraison garantie par retransmission</b> : un jeton ne doit JAMAIS être perdu, sinon la
 *       fourchette disparaît. On réessaie donc avec un délai exponentiel plafonné (Resilience4j
 *       {@link Retry}) jusqu'au succès. Les doublons créés par ces réessais sont sans danger :
 *       le destinataire les reconnaît (numéro de demande, version du jeton).</li>
 *   <li><b>Coupe-circuit</b> ({@link CircuitBreaker}) par pair : après une série d'échecs, on arrête
 *       d'envoyer pendant un moment au lieu de marteler un pair mort (états CLOSED / OPEN / HALF_OPEN,
 *       comme dans le TP Resilience4j).</li>
 *   <li><b>Envoi non bloquant</b> : le protocole dépose le message et continue.</li>
 * </ul>
 *
 * <p>Limite assumée : si un pair est mort DÉFINITIVEMENT, les messages qui lui sont destinés
 * attendent indéfiniment, et un jeton qu'il détenait est perdu. Voir la comparaison avec ZooKeeper.
 */
public class HttpTransport implements Transport, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(HttpTransport.class);

    private final int self;
    private final Map<Integer, PeerChannel> peers = new LinkedHashMap<>();
    private final AtomicLong messagesSent = new AtomicLong();
    private final AtomicLong attemptsFailed = new AtomicLong();
    private final AtomicLong messagesRejected = new AtomicLong();

    public HttpTransport(int self, List<String> peerUrls, Duration maxBackoff) {
        this.self = self;
        for (int id = 0; id < peerUrls.size(); id++) {
            if (id != self) {
                peers.put(id, new PeerChannel(id, peerUrls.get(id), maxBackoff));
            }
        }
    }

    @Override
    public void broadcastRequest(Request request) {
        peers.values().forEach(peer -> peer.send("/protocol/request", request));
    }

    @Override
    public void sendToken(int to, Token token) {
        PeerChannel peer = peers.get(to);
        if (peer == null) {
            throw new IllegalArgumentException("Pair inconnu : " + to);
        }
        peer.send("/protocol/token", token);
    }

    @Override
    public void broadcastRelease(Release release) {
        peers.values().forEach(peer -> peer.send("/protocol/release", release));
    }

    /** État de chaque canal, pour l'observation ({@code GET /protocol/state}). */
    public Map<Integer, String> circuitStates() {
        Map<Integer, String> states = new LinkedHashMap<>();
        peers.forEach((id, peer) -> states.put(id, peer.circuitBreaker.getState().name()));
        return states;
    }

    public long messagesSent() {
        return messagesSent.get();
    }

    /** Messages refusés par le pair (réponse 4xx) : un bug ou une mauvaise configuration, pas une panne. */
    public long messagesRejected() {
        return messagesRejected.get();
    }

    public long attemptsFailed() {
        return attemptsFailed.get();
    }

    @Override
    public void close() {
        peers.values().forEach(peer -> peer.worker.shutdownNow());
    }

    /** Le canal vers UN pair : un thread, un client HTTP, un Retry et un CircuitBreaker. */
    private final class PeerChannel {
        private final int id;
        private final RestClient client;
        private final ExecutorService worker;
        private final Retry retry;
        private final CircuitBreaker circuitBreaker;

        PeerChannel(int id, String url, Duration maxBackoff) {
            this.id = id;
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(Duration.ofMillis(500));
            factory.setReadTimeout(Duration.ofSeconds(2));
            this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
            this.worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "envoi-" + self + "-vers-" + id);
                t.setDaemon(true);
                return t;
            });
            this.retry = Retry.of("pair-" + id, RetryConfig.custom()
                    .maxAttempts(Integer.MAX_VALUE) // on n'abandonne jamais un message du protocole
                    .intervalFunction(IntervalFunction.ofExponentialBackoff(
                            Duration.ofMillis(50), 2.0, maxBackoff))
                    // On réessaie les pannes (connexion, délai, 5xx), PAS les refus (4xx) : un message
                    // refusé le serait à chaque fois, et bloquerait tous les suivants de ce canal.
                    .retryOnException(e -> !Thread.currentThread().isInterrupted()
                            && !(e instanceof HttpClientErrorException))
                    .build());
            this.circuitBreaker = CircuitBreaker.of("pair-" + id, CircuitBreakerConfig.custom()
                    .slidingWindowSize(5)
                    .failureRateThreshold(50)
                    .waitDurationInOpenState(Duration.ofSeconds(2))
                    .permittedNumberOfCallsInHalfOpenState(1)
                    .build());
        }

        void send(String path, Object message) {
            worker.execute(() -> deliver(path, message));
        }

        private void deliver(String path, Object message) {
            Runnable post = () -> client.post().uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(message)
                    .retrieve()
                    .toBodilessEntity();
            Runnable guarded = CircuitBreaker.decorateRunnable(circuitBreaker, () -> {
                try {
                    post.run();
                } catch (RuntimeException e) {
                    attemptsFailed.incrementAndGet();
                    throw e;
                }
            });
            try {
                Retry.decorateRunnable(retry, guarded).run();
                messagesSent.incrementAndGet();
            } catch (HttpClientErrorException e) {
                messagesRejected.incrementAndGet();
                log.error("Message {} REFUSÉ par le philosophe {} ({}) : abandonné", path, id, e.getStatusCode());
            } catch (RuntimeException e) {
                // N'arrive qu'à l'arrêt du service (thread interrompu).
                log.warn("Message {} vers le philosophe {} abandonné : {}", path, id, e.getMessage());
            }
        }
    }
}
