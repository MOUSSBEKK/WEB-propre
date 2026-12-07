package fr.philo.philosopher.events;

import fr.philo.common.PhilosopherEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.time.Duration;

/**
 * Partie 6 — décorateur qui transforme les événements en <b>métriques Micrometer</b>, exposées sur
 * {@code /actuator/prometheus} puis collectées par Prometheus et affichées dans Grafana :
 * <ul>
 *   <li>{@code philosopher_meals_total} : nombre de repas (un COMPTEUR : suffixe _total) ;</li>
 *   <li>{@code philosopher_wait_seconds} : temps entre HUNGRY et EATING (histogramme, d'où les
 *       percentiles p50/p95/p99 côté Prometheus).</li>
 * </ul>
 * C'est le patron <b>Décorateur</b> : on ajoute un comportement sans modifier la boucle ni le transport.
 */
public class MeteredEventPublisher implements EventPublisher {

    private final EventPublisher delegate;
    private final MeterRegistry registry;
    private Counter meals;
    private Timer wait;
    private long hungryAt = -1;

    public MeteredEventPublisher(EventPublisher delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public synchronized void publish(PhilosopherEvent event) {
        if (meals == null) {
            String id = String.valueOf(event.philosopherId());
            meals = Counter.builder("philosopher.meals").description("Repas terminés")
                    .tag("philosopher", id).tag("strategy", event.strategy()).register(registry);
            wait = Timer.builder("philosopher.wait").description("Attente entre HUNGRY et EATING")
                    .tag("philosopher", id).tag("strategy", event.strategy())
                    .publishPercentileHistogram().register(registry);
        }
        switch (event.type()) {
            case HUNGRY -> hungryAt = event.timestamp();
            case EATING -> {
                if (hungryAt >= 0) {
                    wait.record(Duration.ofMillis(Math.max(0, event.timestamp() - hungryAt)));
                }
            }
            case DONE -> meals.increment();
        }
        delegate.publish(event);
    }

    @Override
    public void close() {
        delegate.close();
    }
}
