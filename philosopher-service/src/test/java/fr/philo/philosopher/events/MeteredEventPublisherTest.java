package fr.philo.philosopher.events;

import fr.philo.common.EventType;
import fr.philo.common.PhilosopherEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@DisplayName("Partie 6 — métriques dérivées des événements")
class MeteredEventPublisherTest {

    @Test
    @DisplayName("compte les repas, mesure l'attente, et transmet chaque événement au transport réel")
    void metricsAndDelegation() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        EventPublisher transport = mock(EventPublisher.class);
        MeteredEventPublisher publisher = new MeteredEventPublisher(transport, registry);

        publisher.publish(new PhilosopherEvent(2, EventType.HUNGRY, 1, 1000, List.of(), "token"));
        publisher.publish(new PhilosopherEvent(2, EventType.EATING, 2, 1250, List.of(2, 3), "token"));
        publisher.publish(new PhilosopherEvent(2, EventType.DONE, 3, 1500, List.of(2, 3), "token"));

        assertThat(registry.get("philosopher.meals").tag("philosopher", "2").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("philosopher.wait").tag("strategy", "token").timer().totalTime(TimeUnit.MILLISECONDS))
                .isEqualTo(250.0);
        verify(transport, times(3)).publish(org.mockito.ArgumentMatchers.any());
    }
}
