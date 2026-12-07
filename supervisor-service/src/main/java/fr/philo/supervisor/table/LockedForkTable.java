package fr.philo.supervisor.table;

import fr.philo.common.Forks;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Partie 3.2 — la table des fourchettes AVEC VERROU.
 *
 * <p><b>Section critique.</b> Toute lecture ou écriture de l'état des fourchettes se fait en tenant
 * {@link #lock}. La séquence "vérifier F_i et F_i+1 → les deux sont libres ? → réserver les deux ou
 * refuser" devient ainsi ATOMIQUE : un seul thread Tomcat à la fois l'exécute.
 * <pre>
 *   lock.lock();
 *   try { ... section critique ... } finally { lock.unlock(); }   // finally : toujours déverrouiller
 * </pre>
 * Un {@code synchronized} sur chaque méthode donnerait la même garantie ; {@link ReentrantLock}
 * rend le verrouillage explicite (et offre {@code tryLock} avec délai si besoin).
 *
 * <p><b>Corrections des failles de la partie 2</b> qui relèvent du superviseur :
 * <ul>
 *   <li>course / TOCTOU : décision atomique sous verrou ;</li>
 *   <li>interblocage : "tout ou rien" (plus de détention et attente) ;</li>
 *   <li>restitution par un tiers : refusée si le demandeur n'est pas propriétaire ;</li>
 *   <li>fourchette qui n'est pas la sienne : refusée (règle de la table ronde) ;</li>
 *   <li>réessai : idempotent (redemander ce qu'on possède déjà répond "accordé") ;</li>
 *   <li>famine (option {@code fair}) : on ne "double" pas une demande plus ancienne qui attend.</li>
 * </ul>
 * Reste NON corrigé : un philosophe qui tombe en panne en tenant ses fourchettes les bloque
 * indéfiniment (il faudrait un bail) — c'est ce que ZooKeeper apporte en partie 3.4.
 *
 * <p><b>Limite structurelle</b> : ce verrou est un objet Java, il ne protège qu'UNE instance du
 * superviseur. Avec deux instances (deux JVM), il y aurait deux tables et deux verrous.
 */
public class LockedForkTable implements ForkTable {

    private final int[] owners;
    private final boolean fair;
    private final long waitingTtlMs;
    private final long raceWindowMs;
    private final ReentrantLock lock = new ReentrantLock();
    private final GrantAudit audit = new GrantAudit();

    /** Demandes refusées en attente : philosophe → (ticket d'ancienneté, fourchettes, dernière visite). */
    private final Map<Integer, Waiting> waiting = new HashMap<>();
    private long nextTicket;

    private record Waiting(long ticket, List<Integer> forks, long lastSeen) {
    }

    /**
     * @param fair         active la règle d'ancienneté anti-famine
     * @param waitingTtlMs une demande en attente non renouvelée depuis ce délai est oubliée
     *                     (un philosophe arrêté ne doit pas bloquer les autres pour toujours)
     * @param raceWindowMs pause placée DANS la section critique : avec le verrou, elle ralentit
     *                     mais ne provoque plus aucune violation (utile pour le prouver en test)
     */
    public LockedForkTable(int forks, boolean fair, long waitingTtlMs, long raceWindowMs) {
        this.owners = new int[forks];
        this.fair = fair;
        this.waitingTtlMs = waitingTtlMs;
        this.raceWindowMs = raceWindowMs;
        Arrays.fill(owners, FREE);
    }

    @Override
    public String mode() {
        return fair ? "locked-fair" : "locked";
    }

    @Override
    public int size() {
        return owners.length;
    }

    @Override
    public boolean isAvailable(int fork) {
        checkFork(fork);
        lock.lock();
        try {
            return owners[fork] == FREE;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean take(int fork, int philosopher) {
        checkOwnFork(philosopher, List.of(fork));
        lock.lock();
        try {
            if (owners[fork] == philosopher) {
                return true; // réessai idempotent
            }
            if (owners[fork] != FREE) {
                return false;
            }
            owners[fork] = philosopher;
            audit.granted(fork, philosopher);
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean release(int fork, int philosopher) {
        return releaseAll(philosopher, List.of(fork));
    }

    @Override
    public boolean acquireAll(int philosopher, List<Integer> forks) {
        checkOwnFork(philosopher, forks);
        long now = System.currentTimeMillis();
        lock.lock();
        try {
            // ----- début de la section critique -----
            if (forks.stream().allMatch(f -> owners[f] == philosopher)) {
                return true; // réessai après une réponse perdue : idempotent
            }
            boolean allFree = forks.stream().allMatch(f -> owners[f] == FREE);
            raceWindow();
            if (!allFree || (fair && olderRequestWaitsFor(philosopher, forks, now))) {
                registerWaiting(philosopher, forks, now);
                return false;
            }
            for (int fork : forks) {
                owners[fork] = philosopher;
                audit.granted(fork, philosopher);
            }
            waiting.remove(philosopher);
            return true;
            // ----- fin de la section critique -----
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean releaseAll(int philosopher, List<Integer> forks) {
        forks.forEach(this::checkFork);
        lock.lock();
        try {
            if (!forks.stream().allMatch(f -> owners[f] == philosopher)) {
                return false; // on ne rend pas ce qu'on ne possède pas
            }
            for (int fork : forks) {
                owners[fork] = FREE;
                audit.released(fork, philosopher);
            }
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Règle anti-famine : une demande plus ancienne (ticket plus petit) qui attend une de MES
     * fourchettes passe avant moi. Sans cette règle, deux voisins qui mangent en alternance
     * peuvent affamer indéfiniment le philosophe situé entre eux.
     */
    private boolean olderRequestWaitsFor(int philosopher, List<Integer> forks, long now) {
        waiting.values().removeIf(w -> now - w.lastSeen() > waitingTtlMs);
        long myTicket = waiting.containsKey(philosopher) ? waiting.get(philosopher).ticket() : Long.MAX_VALUE;
        return waiting.entrySet().stream()
                .filter(e -> e.getKey() != philosopher)
                .filter(e -> e.getValue().ticket() < myTicket)
                .anyMatch(e -> e.getValue().forks().stream().anyMatch(forks::contains));
    }

    private void registerWaiting(int philosopher, List<Integer> forks, long now) {
        Waiting previous = waiting.get(philosopher);
        long ticket = previous == null ? nextTicket++ : previous.ticket(); // l'ancienneté est conservée
        waiting.put(philosopher, new Waiting(ticket, List.copyOf(forks), now));
    }

    /** Un philosophe ne peut demander que SES fourchettes : i et (i+1) mod N. */
    private void checkOwnFork(int philosopher, List<Integer> forks) {
        forks.forEach(this::checkFork);
        if (philosopher < 0 || philosopher >= owners.length) {
            throw new IllegalArgumentException("Philosophe " + philosopher + " inconnu");
        }
        List<Integer> allowed = Forks.ringPair(philosopher, owners.length);
        if (!allowed.containsAll(forks)) {
            throw new IllegalArgumentException("Le philosophe " + philosopher + " n'a droit qu'aux fourchettes " + allowed);
        }
    }

    @Override
    public int owner(int fork) {
        checkFork(fork);
        lock.lock();
        try {
            return owners[fork];
        } finally {
            lock.unlock();
        }
    }

    @Override
    public List<String> waitingQueue() {
        lock.lock();
        try {
            return waiting.entrySet().stream()
                    .sorted(Comparator.comparingLong(e -> e.getValue().ticket()))
                    .map(e -> "P" + e.getKey() + " (ticket " + e.getValue().ticket() + ") attend " + e.getValue().forks())
                    .toList();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public GrantAudit audit() {
        return audit;
    }

    @Override
    public void reset() {
        lock.lock();
        try {
            Arrays.fill(owners, FREE);
            waiting.clear();
            audit.reset();
        } finally {
            lock.unlock();
        }
    }

    private void raceWindow() {
        if (raceWindowMs > 0) {
            try {
                Thread.sleep(raceWindowMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
