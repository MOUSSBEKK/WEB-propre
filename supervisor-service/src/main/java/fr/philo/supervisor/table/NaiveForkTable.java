package fr.philo.supervisor.table;

import java.util.Arrays;
import java.util.List;

/**
 * Partie 2 — la table des fourchettes NAÏVE, volontairement fautive.
 *
 * <p>Conformément au sujet, le superviseur ne fait "aucun contrôle global de cohérence" :
 * <ul>
 *   <li>il accorde une fourchette si elle lui paraît libre ;</li>
 *   <li>il accepte n'importe quelle restitution, même par quelqu'un qui ne la détient pas ;</li>
 *   <li>il ne vérifie ni que la fourchette appartient au demandeur, ni s'il a déjà l'autre.</li>
 * </ul>
 *
 * <p>Et surtout : AUCUNE synchronisation. {@link #take} fait "vérifier PUIS agir" en deux temps :
 * deux threads Tomcat peuvent vérifier en même temps, voir tous les deux "libre", et accorder la
 * même fourchette deux fois (condition de course, faille TOCTOU).
 *
 * <p>Les failles sont recensées par {@code NaiveSupervisorFlawsTest}.
 */
public class NaiveForkTable implements ForkTable {

    private final int[] owners;
    private final long raceWindowMs;
    private final GrantAudit audit = new GrantAudit();

    public NaiveForkTable(int forks, long raceWindowMs) {
        this.owners = new int[forks];
        this.raceWindowMs = raceWindowMs;
        Arrays.fill(owners, FREE);
    }

    @Override
    public String mode() {
        return "naive";
    }

    @Override
    public int size() {
        return owners.length;
    }

    @Override
    public boolean isAvailable(int fork) {
        checkFork(fork);
        return owners[fork] == FREE;
    }

    @Override
    public boolean take(int fork, int philosopher) {
        checkFork(fork);
        if (owners[fork] == FREE) {      // 1. VÉRIFIER
            raceWindow();                // ... un autre thread peut vérifier ici aussi ...
            owners[fork] = philosopher;  // 2. AGIR
            audit.granted(fork, philosopher);
            return true;
        }
        return false;
    }

    @Override
    public boolean release(int fork, int philosopher) {
        checkFork(fork);
        // Aucun contrôle : n'importe qui peut libérer n'importe quelle fourchette.
        owners[fork] = FREE;
        audit.released(fork, philosopher);
        return true;
    }

    /**
     * Partie 3.1 — les deux fourchettes d'un coup, mais SANS VERROU.
     *
     * <p>Le "tout ou rien" supprime la détention-et-attente (plus d'interblocage), mais l'opération
     * n'est pas atomique : deux voisins peuvent vérifier en même temps que leurs fourchettes sont
     * libres, puis réserver tous les deux la fourchette qu'ils partagent.
     */
    @Override
    public boolean acquireAll(int philosopher, List<Integer> forks) {
        forks.forEach(this::checkFork);
        boolean allFree = forks.stream().allMatch(f -> owners[f] == FREE);   // 1. VÉRIFIER
        if (!allFree) {
            return false;
        }
        raceWindow();                                                      // ... fenêtre de course ...
        for (int fork : forks) {                                           // 2. RÉSERVER
            owners[fork] = philosopher;
            audit.granted(fork, philosopher);
        }
        return true;
    }

    @Override
    public boolean releaseAll(int philosopher, List<Integer> forks) {
        forks.forEach(fork -> release(fork, philosopher));
        return true;
    }

    @Override
    public int owner(int fork) {
        checkFork(fork);
        return owners[fork];
    }

    @Override
    public GrantAudit audit() {
        return audit;
    }

    @Override
    public void reset() {
        Arrays.fill(owners, FREE);
        audit.reset();
    }

    /** Élargit la fenêtre entre "vérifier" et "agir" (voir {@code supervisor.race-window-ms}). */
    protected void raceWindow() {
        if (raceWindowMs > 0) {
            try {
                Thread.sleep(raceWindowMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
