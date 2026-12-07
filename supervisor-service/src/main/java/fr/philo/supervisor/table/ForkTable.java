package fr.philo.supervisor.table;

import java.util.List;

/**
 * L'état partagé des fourchettes, géré par le superviseur.
 *
 * <p>C'est cette table que plusieurs threads Tomcat modifient en même temps : c'est LA ressource
 * partagée du problème. Deux implémentations :
 * <ul>
 *   <li>{@link NaiveForkTable} : aucun verrou (parties 2 et 3.1) ;</li>
 *   <li>{@link LockedForkTable} : avec verrou (partie 3.2).</li>
 * </ul>
 */
public interface ForkTable {

    int FREE = -1;

    String mode();

    int size();

    /** Partie 2 : "une fourchette est-elle disponible ?" */
    boolean isAvailable(int fork);

    /** Partie 2 : "je prends cette fourchette". Renvoie vrai si elle est accordée. */
    boolean take(int fork, int philosopher);

    /** Partie 2 : "je rends cette fourchette". Renvoie vrai si la restitution est acceptée. */
    boolean release(int fork, int philosopher);

    /**
     * Parties 3.1 et 3.2 : le philosophe demande TOUTES ses fourchettes en une seule requête.
     * Tout ou rien : soit toutes sont réservées pour lui, soit aucune.
     *
     * @return vrai si toutes les fourchettes ont été réservées
     */
    boolean acquireAll(int philosopher, List<Integer> forks);

    /** Rend toutes les fourchettes. Renvoie vrai si la restitution est acceptée. */
    boolean releaseAll(int philosopher, List<Integer> forks);

    /** Propriétaire actuel, ou {@link #FREE}. */
    int owner(int fork);

    /** L'oracle indépendant qui détecte les doubles attributions. */
    GrantAudit audit();

    /** Demandes en attente, de la plus ancienne à la plus récente (vide si non géré). */
    default List<String> waitingQueue() {
        return List.of();
    }

    void reset();

    default void checkFork(int fork) {
        if (fork < 0 || fork >= size()) {
            throw new IllegalArgumentException("Fourchette " + fork + " inexistante (0 à " + (size() - 1) + ")");
        }
    }
}
