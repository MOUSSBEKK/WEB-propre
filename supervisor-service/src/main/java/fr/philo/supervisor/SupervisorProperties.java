package fr.philo.supervisor;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Réglages du superviseur ({@code supervisor.yml}). */
@ConfigurationProperties(prefix = "supervisor")
public class SupervisorProperties {

    /** Nombre de fourchettes (= nombre de philosophes autour de la table). */
    private int forks = 5;

    /**
     * Implémentation de la table des fourchettes :
     * {@code naive} (parties 2 et 3.1, aucun verrou) ou {@code locked} (partie 3.2, avec verrou).
     */
    private String mode = "naive";

    /**
     * Pause artificielle (ms) entre "vérifier que c'est libre" et "réserver", dans la version naïve.
     * Elle ÉLARGIT la fenêtre de la condition de course pour rendre le bug observable à coup sûr
     * pendant une démonstration ou un test. 0 = comportement normal (le bug existe toujours, il est
     * simplement plus rare).
     */
    private long raceWindowMs = 0;

    /** Mode locked : règle d'ancienneté anti-famine. */
    private boolean fair = true;

    /** Mode locked : une demande en attente non renouvelée depuis ce délai (ms) est oubliée. */
    private long waitingTtlMs = 2000;

    public boolean isFair() { return fair; }
    public void setFair(boolean fair) { this.fair = fair; }
    public long getWaitingTtlMs() { return waitingTtlMs; }
    public void setWaitingTtlMs(long waitingTtlMs) { this.waitingTtlMs = waitingTtlMs; }

    public int getForks() { return forks; }
    public void setForks(int forks) { this.forks = forks; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public long getRaceWindowMs() { return raceWindowMs; }
    public void setRaceWindowMs(long raceWindowMs) { this.raceWindowMs = raceWindowMs; }
}
