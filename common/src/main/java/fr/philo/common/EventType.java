package fr.philo.common;

/**
 * Les événements qu'un philosophe envoie au moniteur (imposés par la partie 1 du sujet).
 *
 * <ul>
 *   <li>{@link #HUNGRY} : le philosophe a fini de penser et veut manger ;</li>
 *   <li>{@link #EATING} : il a obtenu ses fourchettes et commence à manger ;</li>
 *   <li>{@link #DONE}   : il a fini de manger, a rendu ses fourchettes et retourne penser.</li>
 * </ul>
 */
public enum EventType {
    HUNGRY,
    EATING,
    DONE
}
