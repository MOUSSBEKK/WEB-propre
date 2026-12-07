package fr.philo.philosopher.core;

import fr.philo.common.EventType;
import fr.philo.common.LamportClock;
import fr.philo.common.PhilosopherEvent;
import fr.philo.philosopher.config.PhilosopherProperties;
import fr.philo.philosopher.events.EventPublisher;
import fr.philo.philosopher.strategy.ForkStrategy;
import fr.philo.philosopher.strategy.SpoiledForkStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhilosopherLoopTest {

    private PhilosopherProperties props;
    private EventPublisher publisher;

    @BeforeEach
    void setUp() {
        props = new PhilosopherProperties();
        props.setId(3);
        props.setThinkMinMs(0);
        props.setThinkMaxMs(2);
        props.setEatMinMs(0);
        props.setEatMaxMs(2);
        publisher = mock(EventPublisher.class);
    }

    @Test
    @DisplayName("un cycle émet HUNGRY, EATING, DONE avec une horloge de Lamport croissante")
    void cycleEmitsEventsInOrder() throws InterruptedException {
        PhilosopherLoop loop = new PhilosopherLoop(props, new SpoiledForkStrategy(), publisher,
                new LamportClock(), new Random(42));

        loop.runOneCycle();
        loop.runOneCycle();

        ArgumentCaptor<PhilosopherEvent> captor = ArgumentCaptor.forClass(PhilosopherEvent.class);
        verify(publisher, times(6)).publish(captor.capture());
        List<PhilosopherEvent> events = captor.getAllValues();
        assertThat(events).extracting(PhilosopherEvent::type).containsExactly(
                EventType.HUNGRY, EventType.EATING, EventType.DONE,
                EventType.HUNGRY, EventType.EATING, EventType.DONE);
        assertThat(events).extracting(PhilosopherEvent::lamport).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
        assertThat(events).allSatisfy(e -> {
            assertThat(e.philosopherId()).isEqualTo(3);
            assertThat(e.strategy()).isEqualTo("spoiled");
        });
        assertThat(loop.getMeals()).isEqualTo(2);
    }

    @Test
    @DisplayName("les fourchettes sont rendues même si le philosophe est interrompu en mangeant")
    void forksAreReleasedOnInterruption() throws Exception {
        props.setEatMinMs(5_000);
        props.setEatMaxMs(5_000);
        ForkStrategy strategy = mock(ForkStrategy.class);
        when(strategy.name()).thenReturn("mock");
        when(strategy.acquire()).thenReturn(List.of(3, 4));
        PhilosopherLoop loop = new PhilosopherLoop(props, strategy, publisher, new LamportClock(), new Random(1));

        Thread t = new Thread(() -> {
            try {
                loop.runOneCycle();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        t.start();
        await().atMost(Duration.ofSeconds(2)).until(() -> loop.getState() == PhilosopherState.EATING);
        t.interrupt();

        verify(strategy, timeout(2000)).release(List.of(3, 4));
    }

    @Test
    @DisplayName("avec philosopher.meals = 4, la boucle s'arrête après 4 repas")
    void stopsAfterConfiguredMeals() {
        props.setMeals(4);
        PhilosopherLoop loop = new PhilosopherLoop(props, new SpoiledForkStrategy(), publisher,
                new LamportClock(), new Random(7));

        loop.start();

        await().atMost(Duration.ofSeconds(5)).until(() -> !loop.isRunning());
        assertThat(loop.getMeals()).isEqualTo(4);
        assertThat(loop.getState()).isEqualTo(PhilosopherState.STOPPED);
        verify(publisher, atLeastOnce()).publish(org.mockito.ArgumentMatchers.any());
    }
}
