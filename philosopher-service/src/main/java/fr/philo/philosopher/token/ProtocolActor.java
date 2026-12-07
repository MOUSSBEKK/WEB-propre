package fr.philo.philosopher.token;

import fr.philo.common.LamportClock;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Le protocole vu comme un <b>acteur</b> : une boîte aux lettres et UN SEUL thread qui traite
 * les messages un par un.
 *
 * <p>Pourquoi ? Les messages arrivent en parallèle (Tomcat traite chaque requête HTTP dans son propre
 * thread) pendant que la boucle du philosophe demande ou rend ses fourchettes. Au lieu de protéger
 * {@link TokenProtocol} par des verrous fins, on dépose chaque événement dans une file et un thread
 * unique les applique dans l'ordre. Il n'y a donc aucune condition de course à l'intérieur du protocole
 * (c'est la leçon de la partie 3.1, appliquée par conception).
 */
public class ProtocolActor implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ProtocolActor.class);

    private final TokenProtocol protocol;
    private final ExecutorService mailbox;

    public ProtocolActor(int self, int count, LamportClock clock, Transport transport) {
        this.protocol = new TokenProtocol(self, count, clock, transport);
        this.mailbox = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "protocole-jetons-" + self);
            t.setDaemon(true);
            return t;
        });
    }

    /** Le philosophe a faim : le futur se termine quand il peut manger. */
    public CompletableFuture<Void> hungry(List<Integer> forks) {
        CompletableFuture<Void> canEat = new CompletableFuture<>();
        submit(() -> {
            try {
                protocol.hungry(forks, () -> canEat.complete(null));
            } catch (RuntimeException e) {
                canEat.completeExceptionally(e); // l'appelant est prévenu au lieu d'attendre indéfiniment
            }
        });
        return canEat;
    }

    public void done() {
        submit(protocol::done);
    }

    /** Abandon de la demande en cours (philosophe arrêté pendant qu'il attend ou mange). */
    public void cancel() {
        submit(protocol::cancel);
    }

    public void deliver(Request request) {
        submit(() -> protocol.onRequest(request));
    }

    public void deliver(Token token) {
        submit(() -> protocol.onToken(token));
    }

    public void deliver(Release release) {
        submit(() -> protocol.onRelease(release));
    }

    /** Réintégration après redémarrage ; le futur se termine quand elle est appliquée. */
    public CompletableFuture<Void> rejoin(List<TokenProtocol.State> peers) {
        return CompletableFuture.runAsync(() -> protocol.rejoin(peers), mailbox);
    }

    /** Régénération d'un jeton perdu, avec une version strictement plus récente que toutes les connues. */
    public CompletableFuture<Long> regenerate(int fork, long version) {
        return CompletableFuture.supplyAsync(() -> {
            protocol.adoptToken(fork, version);
            return protocol.knownVersion(fork);
        }, mailbox);
    }

    /** Lecture de l'état, exécutée elle aussi dans le thread de l'acteur (lecture cohérente). */
    public TokenProtocol.State state() {
        return CompletableFuture.supplyAsync(protocol::state, mailbox).join();
    }

    private void submit(Runnable action) {
        mailbox.execute(() -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                log.error("Erreur dans le protocole par jetons", e);
            }
        });
    }

    @Override
    public void close() {
        mailbox.shutdownNow();
    }
}
