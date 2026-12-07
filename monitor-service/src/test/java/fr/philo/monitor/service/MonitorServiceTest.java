package fr.philo.monitor.service;

import fr.philo.common.EventType;
import fr.philo.common.PhilosopherEvent;
import fr.philo.monitor.MonitorProperties;
import fr.philo.monitor.service.MonitorModels.AnomalyType;
import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.RecordedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class MonitorServiceTest {

    private MonitorProperties props;
    private MonitorService monitor;

    @BeforeEach
    void setUp() {
        props = new MonitorProperties();
        monitor = new MonitorService(props);
    }

    private static PhilosopherEvent ev(int id, EventType type, long lamport, long ts, Integer... forks) {
        return new PhilosopherEvent(id, type, lamport, ts, List.of(forks), "test");
    }

    @Test
    @DisplayName("un cycle HUNGRY → EATING → DONE compte un repas et mesure l'attente")
    void oneMeal() {
        monitor.record(ev(0, EventType.HUNGRY, 1, 1000));
        monitor.record(ev(0, EventType.EATING, 2, 1300, 0, 1));
        monitor.record(ev(0, EventType.DONE, 3, 1800, 0, 1));

        MonitorSnapshot s = monitor.snapshot();
        assertThat(s.totalMeals()).isEqualTo(1);
        assertThat(s.philosophers().get(0).state()).isEqualTo("THINKING");
        assertThat(s.philosophers().get(0).maxWaitMs()).isEqualTo(300);
        assertThat(s.anomalyCounts()).isEmpty();
    }

    @Test
    @DisplayName("un événement arrivé en retard est réordonné par l'horloge de Lamport et signalé")
    void outOfOrderEventIsReordered() {
        monitor.record(ev(0, EventType.HUNGRY, 1, 1000));
        monitor.record(ev(0, EventType.DONE, 3, 1800));
        monitor.record(ev(0, EventType.EATING, 2, 1300)); // arrive après DONE

        List<RecordedEvent> history = monitor.history(0, 10);
        assertThat(history).extracting(r -> r.event().type())
                .containsExactly(EventType.HUNGRY, EventType.EATING, EventType.DONE);
        assertThat(history.get(1).outOfOrder()).isTrue();
        assertThat(monitor.snapshot().anomalyCounts()).containsKey(AnomalyType.OUT_OF_ORDER);
    }

    @Test
    @DisplayName("un enchaînement impossible (EATING sans HUNGRY) est signalé")
    void invalidTransition() {
        monitor.record(ev(0, EventType.EATING, 1, 1000));
        assertThat(monitor.snapshot().anomalyCounts()).containsEntry(AnomalyType.INVALID_TRANSITION, 1L);
    }

    @Test
    @DisplayName("oracle : deux repas qui se chevauchent sur la même fourchette = violation d'exclusion mutuelle")
    void mutualExclusionViolation() {
        // P0 mange avec (0,1) de 1000 à 2000 ; P1 mange avec (1,2) de 1500 à 2500 : la fourchette 1 est partagée.
        monitor.record(ev(0, EventType.HUNGRY, 1, 900));
        monitor.record(ev(1, EventType.HUNGRY, 1, 900));
        monitor.record(ev(0, EventType.EATING, 2, 1000, 0, 1));
        monitor.record(ev(1, EventType.EATING, 2, 1500, 1, 2));
        monitor.record(ev(0, EventType.DONE, 3, 2000, 0, 1));
        monitor.record(ev(1, EventType.DONE, 3, 2500, 1, 2));

        assertThat(monitor.snapshot().anomalyCounts()).containsEntry(AnomalyType.MUTUAL_EXCLUSION, 1L);
    }

    @Test
    @DisplayName("oracle : un DONE retardé dans le réseau ne crée pas de fausse alerte")
    void delayedDoneIsNotAViolation() {
        // P0 mange de 1000 à 2000, P1 de 2100 à 3000 avec la même fourchette, mais le DONE de P0 arrive en dernier.
        monitor.record(ev(0, EventType.HUNGRY, 1, 900));
        monitor.record(ev(1, EventType.HUNGRY, 1, 900));
        monitor.record(ev(0, EventType.EATING, 2, 1000, 0, 1));
        monitor.record(ev(1, EventType.EATING, 2, 2100, 1, 2));
        monitor.record(ev(1, EventType.DONE, 3, 3000, 1, 2));
        monitor.record(ev(0, EventType.DONE, 3, 2000, 0, 1));

        assertThat(monitor.snapshot().anomalyCounts()).doesNotContainKey(AnomalyType.MUTUAL_EXCLUSION);
    }

    @Test
    @DisplayName("philosophes gâtés : plusieurs mangent en même temps sans aucune violation")
    void spoiledPhilosophersEatTogether() {
        for (int id = 0; id < 3; id++) {
            monitor.record(ev(id, EventType.HUNGRY, 1, 1000));
            monitor.record(ev(id, EventType.EATING, 2, 1000));
        }
        MonitorSnapshot s = monitor.snapshot();
        assertThat(s.maxConcurrentEaters()).isEqualTo(3);
        assertThat(s.anomalyCounts()).isEmpty();
    }

    @Test
    @DisplayName("interblocage probable : tous affamés depuis plus du seuil")
    void suspectedDeadlock() {
        props.setLongWaitMs(100);
        long longAgo = System.currentTimeMillis() - 10_000;
        monitor.record(ev(0, EventType.HUNGRY, 1, longAgo));
        monitor.record(ev(1, EventType.HUNGRY, 1, longAgo));
        assertThat(monitor.snapshot().suspectedDeadlock()).isTrue();
    }

    @Test
    @DisplayName("ordre total (Lamport, id) sur tous les philosophes")
    void globalHistoryOrder() {
        monitor.record(ev(1, EventType.HUNGRY, 2, 0));
        monitor.record(ev(0, EventType.HUNGRY, 2, 0));
        monitor.record(ev(2, EventType.HUNGRY, 1, 0));
        assertThat(monitor.history(null, 10)).extracting(r -> r.event().philosopherId())
                .containsExactly(2, 0, 1);
    }

    @Test
    @DisplayName("indice de Jain : 1 si équitable, 1/n si un seul mange")
    void jainIndex() {
        assertThat(MonitorService.jainIndex(new int[]{5, 5, 5, 5})).isEqualTo(1.0);
        assertThat(MonitorService.jainIndex(new int[]{8, 0, 0, 0})).isCloseTo(0.25, within(1e-9));
        assertThat(MonitorService.jainIndex(new int[]{})).isEqualTo(1.0);
    }
}
