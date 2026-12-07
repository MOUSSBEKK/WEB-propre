package fr.philo.philosopher.strategy;

import java.util.List;

/**
 * Façon d'obtenir et de rendre les fourchettes (patron de conception <b>Strategy</b>).
 *
 * <p>La boucle du philosophe (penser → faim → manger) est TOUJOURS la même ; seule cette stratégie
 * change d'une partie du sujet à l'autre. On compare ainsi les solutions "à armes égales".
 * La stratégie active est choisie par la propriété {@code philosopher.strategy}.
 *
 * <ul>
 *   <li>{@code spoiled} (partie 1) : chacun a ses couverts, aucune fourchette partagée ;</li>
 *   <li>{@code naive} (partie 2) : superviseur interrogé fourchette par fourchette ;</li>
 *   <li>{@code supervisor} (parties 3.1 / 3.2) : les deux fourchettes demandées d'un coup ;</li>
 *   <li>{@code token} (partie 3.3) : protocole distribué par jetons ;</li>
 *   <li>{@code zookeeper} (partie 3.4) : verrous distribués ZooKeeper.</li>
 * </ul>
 */
public interface ForkStrategy {

    /** Nom de la stratégie, envoyé au moniteur avec chaque événement. */
    String name();

    /**
     * Bloque jusqu'à obtention des fourchettes nécessaires pour manger.
     *
     * @return les numéros des fourchettes obtenues (vide si aucune n'est nécessaire)
     * @throws InterruptedException si le philosophe est arrêté pendant l'attente
     */
    List<Integer> acquire() throws InterruptedException;

    /** Rend les fourchettes obtenues par {@link #acquire()}. */
    void release(List<Integer> forks);
}
