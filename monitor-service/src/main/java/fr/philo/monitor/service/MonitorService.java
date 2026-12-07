package fr.philo.monitor.service;

import fr.philo.common.EventType;
import fr.philo.common.PhilosopherEvent;
import fr.philo.monitor.MonitorProperties;
import fr.philo.monitor.service.MonitorModels.Anomaly;
import fr.philo.monitor.service.MonitorModels.AnomalyType;
import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import fr.philo.monitor.service.MonitorModels.RecordedEvent;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Cœur du moniteur : enregistre les événements et calcule les indicateurs.
 *
 * <p><b>Concurrence</b> : Tomcat appelle {@link #record} depuis plusieurs threads en même temps
 * (une requête HTTP = un thread). Ce service est un singleton Spring partagé : toutes les méthodes
 * publiques sont donc {@code synchronized}. C'est exactement le problème de la partie 3.1, réglé ici
 * par un verrou dès le départ.
 *
 * <p><b>Reconstruction de l'historique</b> : les événements d'un philosophe sont rangés par horloge
 * de Lamport, pas par ordre d'arrivée. Un événement arrivé en retard est remis à sa place et signalé.
 * L'ordre global proposé par {@link #history} trie par (Lamport, identifiant) : c'est un ordre total
 * cohérent avec la causalité, mais en partie 1 (aucun message entre philosophes) il ne dit rien de
 * l'ordre réel entre deux philosophes différents.
 *
 * <p><b>Oracle d'exclusion mutuelle</b> : pour chaque repas on garde l'intervalle [EATING, DONE]
 * (heure murale du philosophe). Deux intervalles qui se chevauchent sur une même fourchette signalent
 * une violation. On ne compare que des intervalles TERMINÉS : un DONE en retard dans le réseau ne
 * peut donc pas créer de fausse alerte. Limite : l'heure murale n'est fiable que si les horloges des
 * machines sont synchronisées (vrai sur une même machine ; approximatif en réseau).
 */
@Service
public class MonitorService {

    private static final int MAX_INTERVALS = 1000;
    private static final int MAX_ANOMALIES = 200;

    private final MonitorProperties props;

    private final Map<Integer, Track> tracks = new TreeMap<>();
    private final Deque<RecordedEvent> received = new ArrayDeque<>();
    private final Deque<Anomaly> anomalies = new ArrayDeque<>();
    private final Map<AnomalyType, Long> anomalyCounts = new EnumMap<>(AnomalyType.class);
    private final Deque<Interval> closedIntervals = new ArrayDeque<>();
    private final Set<String> reportedViolations = new HashSet<>();
    private long receivedSeq;
    private int maxConcurrentEaters;

    public MonitorService(MonitorProperties props) {
        this.props = props;
    }

    /** Ce que le moniteur sait d'un philosophe. */
    private static final class Track {
        final int id;
        String state = "UNKNOWN";
        String strategy = "";
        EventType lastType;
        long lastLamport = Long.MIN_VALUE;
        long hungryTs = -1;
        int meals;
        long totalWaitMs;
        long maxWaitMs;
        int waits;
        List<Integer> forks = List.of();
        Interval open;
        final List<RecordedEvent> history = new ArrayList<>();

        Track(int id) {
            this.id = id;
        }
    }

    /** Période [start, end] pendant laquelle un philosophe a mangé avec certaines fourchettes. */
    private record Interval(int philosopher, List<Integer> forks, long start, long end) {
        boolean overlaps(Interval other) {
            return start < other.end && other.start < end;
        }

        boolean sharesForkWith(Interval other) {
            return forks.stream().anyMatch(other.forks::contains);
        }
    }

    // ------------------------------------------------------------------ enregistrement

    public synchronized void record(PhilosopherEvent event) {
        long now = System.currentTimeMillis();
        Track track = tracks.computeIfAbsent(event.philosopherId(), Track::new);
        boolean outOfOrder = event.lamport() <= track.lastLamport;
        RecordedEvent recorded = new RecordedEvent(event, ++receivedSeq, now, outOfOrder);

        insertByLamport(track.history, recorded);
        received.addLast(recorded);
        trim(received, props.getRecentEvents() * 10);

        if (outOfOrder) {
            // Un événement plus ancien arrive après un plus récent : on le range dans l'historique
            // mais on ne l'applique pas à l'état courant (ce serait revenir en arrière).
            addAnomaly(AnomalyType.OUT_OF_ORDER, "Philosophe " + event.philosopherId() + " : événement "
                    + event.type() + " (Lamport " + event.lamport() + ") reçu après Lamport "
                    + track.lastLamport + ", réordonné", List.of(event.philosopherId()), now);
            return;
        }

        if (!isValidTransition(track.lastType, event.type())) {
            addAnomaly(AnomalyType.INVALID_TRANSITION, "Philosophe " + event.philosopherId() + " : "
                    + (track.lastType == null ? "début" : track.lastType) + " → " + event.type()
                    + " (événement perdu ?)", List.of(event.philosopherId()), now);
        }

        track.lastType = event.type();
        track.lastLamport = event.lamport();
        track.strategy = event.strategy();

        switch (event.type()) {
            case HUNGRY -> {
                track.state = "HUNGRY";
                track.hungryTs = event.timestamp();
                track.forks = List.of();
            }
            case EATING -> {
                track.state = "EATING";
                track.forks = event.forks();
                if (track.hungryTs >= 0) {
                    long wait = Math.max(0, event.timestamp() - track.hungryTs);
                    track.totalWaitMs += wait;
                    track.maxWaitMs = Math.max(track.maxWaitMs, wait);
                    track.waits++;
                }
                track.hungryTs = -1;
                track.open = new Interval(event.philosopherId(), event.forks(), event.timestamp(), Long.MAX_VALUE);
                int eating = (int) tracks.values().stream().filter(t -> "EATING".equals(t.state)).count();
                maxConcurrentEaters = Math.max(maxConcurrentEaters, eating);
            }
            case DONE -> {
                track.state = "THINKING";
                track.meals++;
                track.forks = List.of();
                if (track.open != null) {
                    Interval closed = new Interval(track.id, track.open.forks(), track.open.start(),
                            Math.max(track.open.start(), event.timestamp()));
                    track.open = null;
                    checkMutualExclusion(closed, now);
                    closedIntervals.addLast(closed);
                    trim(closedIntervals, MAX_INTERVALS);
                }
            }
        }
    }

    private static boolean isValidTransition(EventType previous, EventType next) {
        return switch (next) {
            case HUNGRY -> previous == null || previous == EventType.DONE;
            case EATING -> previous == EventType.HUNGRY;
            case DONE -> previous == EventType.EATING;
        };
    }

    private void checkMutualExclusion(Interval interval, long now) {
        if (interval.forks().isEmpty()) {
            return; // philosophes gâtés : aucune fourchette partagée
        }
        for (Interval other : closedIntervals) {
            if (other.philosopher() != interval.philosopher()
                    && interval.sharesForkWith(other) && interval.overlaps(other)) {
                String key = Math.min(interval.philosopher(), other.philosopher()) + ":"
                        + Math.max(interval.philosopher(), other.philosopher()) + ":"
                        + Math.min(interval.start(), other.start());
                if (reportedViolations.add(key)) {
                    List<Integer> shared = interval.forks().stream().filter(other.forks()::contains).toList();
                    addAnomaly(AnomalyType.MUTUAL_EXCLUSION, "Philosophes " + other.philosopher() + " et "
                            + interval.philosopher() + " ont mangé en même temps avec la fourchette " + shared,
                            List.of(other.philosopher(), interval.philosopher()), now);
                }
            }
        }
    }

    private void addAnomaly(AnomalyType type, String message, List<Integer> philosophers, long now) {
        anomalies.addLast(new Anomaly(type, message, philosophers, now));
        trim(anomalies, MAX_ANOMALIES);
        anomalyCounts.merge(type, 1L, Long::sum);
    }

    private void insertByLamport(List<RecordedEvent> history, RecordedEvent event) {
        int index = history.size();
        while (index > 0 && history.get(index - 1).event().lamport() > event.event().lamport()) {
            index--;
        }
        history.add(index, event);
        if (history.size() > props.getHistorySize()) {
            history.remove(0);
        }
    }

    private static <T> void trim(Deque<T> deque, int max) {
        while (deque.size() > max) {
            deque.removeFirst();
        }
    }

    // ------------------------------------------------------------------ lecture

    public synchronized MonitorSnapshot snapshot() {
        long now = System.currentTimeMillis();
        List<PhilosopherStatus> statuses = new ArrayList<>();
        for (Track t : tracks.values()) {
            long waiting = "HUNGRY".equals(t.state) && t.hungryTs >= 0 ? Math.max(0, now - t.hungryTs) : 0;
            statuses.add(new PhilosopherStatus(t.id, t.state, t.strategy, t.meals,
                    t.lastLamport == Long.MIN_VALUE ? 0 : t.lastLamport, waiting,
                    waiting > props.getLongWaitMs(),
                    t.waits == 0 ? 0 : (double) t.totalWaitMs / t.waits, t.maxWaitMs, t.forks, t.history.size()));
        }
        int totalMeals = statuses.stream().mapToInt(PhilosopherStatus::meals).sum();
        boolean deadlock = statuses.size() >= 2 && statuses.stream().allMatch(PhilosopherStatus::blocked);

        List<RecordedEvent> recent = new ArrayList<>(received);
        Collections.reverse(recent);
        List<Anomaly> recentAnomalies = new ArrayList<>(anomalies);
        Collections.reverse(recentAnomalies);

        return new MonitorSnapshot(now, statuses.size(), receivedSeq, totalMeals,
                jainIndex(statuses.stream().mapToInt(PhilosopherStatus::meals).toArray()),
                maxConcurrentEaters, deadlock, new EnumMap<>(anomalyCounts),
                recentAnomalies.stream().limit(20).toList(), statuses,
                recent.stream().limit(props.getRecentEvents()).toList());
    }

    /**
     * Historique reconstruit, du plus ancien au plus récent.
     *
     * @param philosopherId un philosophe précis (trié par Lamport), ou {@code null} pour l'ordre
     *                      total (Lamport, identifiant) sur tous les philosophes
     * @param limit         nombre maximal d'événements renvoyés (les plus récents)
     */
    public synchronized List<RecordedEvent> history(Integer philosopherId, int limit) {
        List<RecordedEvent> result;
        if (philosopherId != null) {
            Track t = tracks.get(philosopherId);
            result = t == null ? List.of() : new ArrayList<>(t.history);
        } else {
            result = new ArrayList<>();
            tracks.values().forEach(t -> result.addAll(t.history));
            result.sort(Comparator.comparingLong((RecordedEvent r) -> r.event().lamport())
                    .thenComparingInt(r -> r.event().philosopherId()));
        }
        int from = Math.max(0, result.size() - limit);
        return List.copyOf(result.subList(from, result.size()));
    }

    public synchronized void reset() {
        tracks.clear();
        received.clear();
        anomalies.clear();
        anomalyCounts.clear();
        closedIntervals.clear();
        reportedViolations.clear();
        receivedSeq = 0;
        maxConcurrentEaters = 0;
    }

    /**
     * Indice d'équité de Jain : (Σx)² / (n · Σx²). Vaut 1 si tout le monde a mangé autant,
     * et tend vers 1/n si un seul philosophe mange.
     */
    public static double jainIndex(int[] values) {
        if (values.length == 0) {
            return 1.0;
        }
        double sum = 0;
        double sumOfSquares = 0;
        for (int v : values) {
            sum += v;
            sumOfSquares += (double) v * v;
        }
        return sumOfSquares == 0 ? 1.0 : (sum * sum) / (values.length * sumOfSquares);
    }
}
