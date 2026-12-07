package fr.philo.monitor.service;

import fr.philo.common.PhilosopherEvent;

import java.util.List;
import java.util.Map;

/** Objets renvoyés par l'API du moniteur (tous immuables, sérialisés en JSON). */
public final class MonitorModels {

    private MonitorModels() {
    }

    /**
     * Un événement tel que reçu par le moniteur.
     *
     * @param receivedSeq numéro d'arrivée au moniteur (ordre de réception, pas ordre réel)
     * @param outOfOrder  vrai si l'événement est arrivé APRÈS un événement plus récent du même
     *                    philosophe (horloge de Lamport plus petite) : il a été réordonné
     */
    public record RecordedEvent(PhilosopherEvent event, long receivedSeq, long receivedAt, boolean outOfOrder) {
    }

    public enum AnomalyType {
        /** Événement reçu dans le désordre (réordonné grâce à l'horloge de Lamport). */
        OUT_OF_ORDER,
        /** Enchaînement impossible (ex. EATING sans HUNGRY) : un événement a sans doute été perdu. */
        INVALID_TRANSITION,
        /** Deux philosophes ont mangé en même temps avec une même fourchette. */
        MUTUAL_EXCLUSION
    }

    public record Anomaly(AnomalyType type, String message, List<Integer> philosophers, long detectedAt) {
    }

    /**
     * État d'un philosophe vu par le moniteur.
     *
     * @param waitingMs depuis combien de temps il attend (0 s'il n'a pas faim)
     * @param blocked   vrai s'il attend depuis plus de {@code monitor.long-wait-ms}
     */
    public record PhilosopherStatus(int id, String state, String strategy, int meals, long lastLamport,
                                    long waitingMs, boolean blocked, double avgWaitMs, long maxWaitMs,
                                    List<Integer> forks, int events) {
    }

    /**
     * Vue d'ensemble renvoyée par {@code GET /api/state}.
     *
     * @param jainIndex           indice d'équité de Jain sur le nombre de repas (1 = parfaitement équitable)
     * @param maxConcurrentEaters nombre maximal de philosophes vus en train de manger en même temps
     * @param suspectedDeadlock   tous les philosophes ont faim et sont bloqués : interblocage probable
     */
    public record MonitorSnapshot(long generatedAt, int philosopherCount, long totalEvents, int totalMeals,
                                  double jainIndex, int maxConcurrentEaters, boolean suspectedDeadlock,
                                  Map<AnomalyType, Long> anomalyCounts, List<Anomaly> recentAnomalies,
                                  List<PhilosopherStatus> philosophers, List<RecordedEvent> recentEvents) {
    }
}
