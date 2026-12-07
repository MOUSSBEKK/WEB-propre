package fr.philo.common;

/**
 * Horloge logique de Lamport (1978).
 *
 * <p>Règles :
 * <ol>
 *   <li>avant chaque événement local (ou envoi de message) : {@code C = C + 1} ({@link #tick()}) ;</li>
 *   <li>on joint la valeur de C à chaque message envoyé ;</li>
 *   <li>à la réception d'un message portant {@code Cm} : {@code C = max(C, Cm) + 1} ({@link #onReceive(long)}).</li>
 * </ol>
 *
 * <p>Propriété garantie : si a précède causalement b, alors C(a) &lt; C(b).
 * La réciproque est FAUSSE : C(a) &lt; C(b) ne prouve pas que a a causé b.
 * Pour un ordre total, on départage les égalités par l'identifiant du processus : (C, id).
 *
 * <p>Les méthodes sont {@code synchronized} car l'horloge est partagée entre plusieurs threads
 * (boucle du philosophe + threads HTTP qui reçoivent des messages).
 */
public final class LamportClock {

    private long value;

    public LamportClock() {
        this(0);
    }

    public LamportClock(long initial) {
        this.value = initial;
    }

    /** Événement local ou envoi de message : incrémente puis renvoie la nouvelle valeur. */
    public synchronized long tick() {
        return ++value;
    }

    /** Réception d'un message horodaté {@code remote} : max(local, remote) + 1. */
    public synchronized long onReceive(long remote) {
        value = Math.max(value, remote) + 1;
        return value;
    }

    /** Lecture sans modification (pour l'affichage ou les tests). */
    public synchronized long current() {
        return value;
    }
}
