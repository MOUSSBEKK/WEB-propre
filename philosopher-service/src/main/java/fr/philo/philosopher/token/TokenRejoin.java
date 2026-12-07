package fr.philo.philosopher.token;

import fr.philo.philosopher.config.PhilosopherProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Réintégration au démarrage ({@link TokenProtocol#rejoin}), avec deux garde-fous issus de la relecture :
 * <ul>
 *   <li><b>Porte fermée tant que la réintégration n'est pas faite</b> : les messages du protocole reçus
 *       avant sont refusés en 503 ({@link ProtocolController}) et seront retransmis par leurs expéditeurs.
 *       Sinon, un vieux jeton retransmis pourrait être accepté AVANT que le philosophe ne connaisse les
 *       versions à jour, ce qui créerait un doublon.</li>
 *   <li><b>Attendre TOUS les pairs</b> (au plus {@code philosopher.token.rejoin-timeout-ms}) : conclure
 *       qu'un jeton n'a jamais circulé alors qu'un pair injoignable le détient créerait un doublon.</li>
 * </ul>
 * La réintégration s'exécute dans un thread à part : le serveur HTTP est déjà démarré (les pairs
 * peuvent lire notre état), et la boucle du philosophe attend {@link #ready()} avant de demander à manger.
 */
@Component
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "token")
public class TokenRejoin {

    private static final Logger log = LoggerFactory.getLogger(TokenRejoin.class);

    private final ProtocolActor actor;
    private final PeerStates peers;
    private final long timeoutMs;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();

    public TokenRejoin(ProtocolActor actor, PeerStates peers, PhilosopherProperties props) {
        this.actor = actor;
        this.peers = peers;
        this.timeoutMs = props.getToken().getRejoinTimeoutMs();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        Thread thread = new Thread(this::rejoin, "reintegration");
        thread.setDaemon(true);
        thread.start();
    }

    private void rejoin() {
        try {
            long deadline = System.currentTimeMillis() + timeoutMs;
            Map<Integer, TokenProtocol.State> states = peers.fetch();
            while (states.size() < peers.peerCount() && System.currentTimeMillis() < deadline) {
                Thread.sleep(500);
                states = peers.fetch();
            }
            if (states.size() < peers.peerCount()) {
                log.warn("Réintégration avec {} pair(s) joignable(s) sur {} : risque résiduel si un pair absent "
                        + "détient notre jeton", states.size(), peers.peerCount());
            }
            actor.rejoin(new ArrayList<>(states.values())).join();
            log.info("Réintégration : {} pair(s) joignable(s) sur {}, jetons détenus {}", states.size(),
                    peers.peerCount(), actor.state().heldTokens().keySet());
            ready.complete(null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ready.completeExceptionally(e);
        } catch (RuntimeException e) {
            log.error("Réintégration impossible", e);
            ready.completeExceptionally(e);
        }
    }

    /** Terminé quand la réintégration est appliquée : avant, on ne mange pas et on refuse les messages. */
    public CompletableFuture<Void> ready() {
        return ready;
    }

    public boolean isReady() {
        return ready.isDone() && !ready.isCompletedExceptionally();
    }
}
