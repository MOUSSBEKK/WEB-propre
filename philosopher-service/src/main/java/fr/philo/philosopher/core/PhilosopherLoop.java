package fr.philo.philosopher.core;

import fr.philo.common.EventType;
import fr.philo.common.LamportClock;
import fr.philo.common.PhilosopherEvent;
import fr.philo.philosopher.config.PhilosopherProperties;
import fr.philo.philosopher.events.EventPublisher;
import fr.philo.philosopher.strategy.ForkStrategy;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * La vie d'un philosophe : PENSER → AVOIR FAIM → MANGER → PENSER… (boucle infinie du sujet).
 *
 * <p>Cette boucle est identique pour toutes les parties : seule la {@link ForkStrategy} change.
 * Elle tourne dans un thread dédié, démarré quand l'application Spring est prête.
 *
 * <p>Ordre des événements, choisi pour que le moniteur ne voie jamais de faux conflit :
 * EATING est émis APRÈS avoir obtenu les fourchettes, et DONE AVANT de les rendre.
 * L'intervalle [EATING, DONE] vu par le moniteur est donc inclus dans la période où les fourchettes
 * sont réellement détenues.
 */
@Component
public class PhilosopherLoop {

    private static final Logger log = LoggerFactory.getLogger(PhilosopherLoop.class);

    private final PhilosopherProperties props;
    private final ForkStrategy strategy;
    private final EventPublisher publisher;
    private final LamportClock clock;
    private final Random random;

    private volatile PhilosopherState state = PhilosopherState.STOPPED;
    private volatile boolean running;
    private volatile long lastWaitMs;
    private final AtomicInteger meals = new AtomicInteger();
    private Thread thread;

    public PhilosopherLoop(PhilosopherProperties props, ForkStrategy strategy, EventPublisher publisher,
                           LamportClock clock, Random random) {
        this.props = props;
        this.strategy = strategy;
        this.publisher = publisher;
        this.clock = clock;
        this.random = random;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (props.isAutoStart()) {
            start();
        }
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        thread = new Thread(this::run, "philosophe-" + props.getId());
        thread.start();
        log.info("Philosophe {} démarré (stratégie {})", props.getId(), strategy.name());
    }

    @PreDestroy
    public synchronized void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void run() {
        try {
            while (running && (props.getMeals() == 0 || meals.get() < props.getMeals())) {
                runOneCycle();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.error("Philosophe {} arrêté sur erreur", props.getId(), e);
        } finally {
            running = false;
            state = PhilosopherState.STOPPED;
        }
    }

    /** Un cycle complet. Visible pour les tests : on peut l'appeler sans démarrer de thread. */
    void runOneCycle() throws InterruptedException {
        state = PhilosopherState.THINKING;
        Thread.sleep(randomBetween(props.getThinkMinMs(), props.getThinkMaxMs()));

        state = PhilosopherState.HUNGRY;
        long hungryAt = System.currentTimeMillis();
        publish(EventType.HUNGRY, List.of());

        List<Integer> forks = strategy.acquire();
        try {
            lastWaitMs = System.currentTimeMillis() - hungryAt;
            state = PhilosopherState.EATING;
            publish(EventType.EATING, forks);
            Thread.sleep(randomBetween(props.getEatMinMs(), props.getEatMaxMs()));
            meals.incrementAndGet();
            publish(EventType.DONE, forks);
        } finally {
            // "finally" : même si le philosophe est interrompu en mangeant, il rend ses fourchettes.
            strategy.release(forks);
            state = PhilosopherState.THINKING;
        }
    }

    private void publish(EventType type, List<Integer> forks) {
        PhilosopherEvent event = new PhilosopherEvent(
                props.getId(), type, clock.tick(), System.currentTimeMillis(), forks, strategy.name());
        log.debug("{}", event);
        publisher.publish(event);
    }

    private long randomBetween(long min, long max) {
        return max <= min ? min : min + (long) (random.nextDouble() * (max - min));
    }

    public PhilosopherState getState() {
        return state;
    }

    public int getMeals() {
        return meals.get();
    }

    public long getLastWaitMs() {
        return lastWaitMs;
    }

    public boolean isRunning() {
        return running;
    }
}
