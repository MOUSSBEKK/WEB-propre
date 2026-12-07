package fr.philo.philosopher.token;

import fr.philo.common.LamportClock;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Un réseau SIMULÉ entre N acteurs du protocole (les vrais {@link ProtocolActor}), pour tester le
 * protocole sous des conditions difficiles, reproductibles et rapides :
 * <ul>
 *   <li><b>délais aléatoires</b>, donc messages livrés dans le désordre ;</li>
 *   <li><b>doublons</b> (comme une retransmission après un timeout) ;</li>
 *   <li><b>coupures</b> de liens : les messages sont retenus puis livrés à la réparation
 *       (comme le fait le transport HTTP, qui retransmet jusqu'au succès).</li>
 * </ul>
 */
public class SimulatedNetwork implements AutoCloseable {

    private final ProtocolActor[] actors;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);
    private final int maxDelayMs;
    private final double duplicateRate;
    private final Set<String> cutLinks = ConcurrentHashMap.newKeySet();
    private final AtomicLong originalMessages = new AtomicLong();
    private final AtomicLong deliveries = new AtomicLong();

    public SimulatedNetwork(int count, int maxDelayMs, double duplicateRate) {
        this.maxDelayMs = maxDelayMs;
        this.duplicateRate = duplicateRate;
        this.actors = new ProtocolActor[count];
        for (int i = 0; i < count; i++) {
            actors[i] = new ProtocolActor(i, count, new LamportClock(), new NodeTransport(i));
        }
    }

    public ProtocolActor actor(int id) {
        return actors[id];
    }

    public int size() {
        return actors.length;
    }

    /** Coupe le lien from → to : les messages sont retenus (retransmis) jusqu'à la réparation. */
    public void cut(int from, int to) {
        cutLinks.add(from + ">" + to);
    }

    public void heal() {
        cutLinks.clear();
    }

    public long originalMessages() {
        return originalMessages.get();
    }

    private final class NodeTransport implements Transport {
        private final int self;

        NodeTransport(int self) {
            this.self = self;
        }

        @Override
        public void broadcastRequest(Request request) {
            for (int to = 0; to < actors.length; to++) {
                if (to != self) {
                    send(self, to, a -> a.deliver(request));
                }
            }
        }

        @Override
        public void sendToken(int to, Token token) {
            send(self, to, a -> a.deliver(token));
        }

        @Override
        public void broadcastRelease(Release release) {
            for (int to = 0; to < actors.length; to++) {
                if (to != self) {
                    send(self, to, a -> a.deliver(release));
                }
            }
        }
    }

    private void send(int from, int to, Consumer<ProtocolActor> delivery) {
        originalMessages.incrementAndGet();
        schedule(from, to, delivery);
        if (ThreadLocalRandom.current().nextDouble() < duplicateRate) {
            schedule(from, to, delivery); // doublon, livré à un autre moment
        }
    }

    private void schedule(int from, int to, Consumer<ProtocolActor> delivery) {
        long delay = maxDelayMs == 0 ? 0 : ThreadLocalRandom.current().nextLong(maxDelayMs + 1);
        scheduler.schedule(() -> {
            if (cutLinks.contains(from + ">" + to)) {
                schedule(from, to, delivery); // lien coupé : on retransmettra plus tard
                return;
            }
            deliveries.incrementAndGet();
            delivery.accept(actors[to]);
        }, delay, TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        for (ProtocolActor actor : actors) {
            actor.close();
        }
    }
}
