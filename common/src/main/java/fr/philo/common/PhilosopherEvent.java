package fr.philo.common;

import java.util.List;

/**
 * Un événement émis par un philosophe et reçu par le moniteur.
 *
 * <p>C'est un {@code record} Java : un objet immuable dont Jackson sait faire le JSON tout seul.
 *
 * @param philosopherId identifiant du philosophe (0 à N-1)
 * @param type          HUNGRY, EATING ou DONE
 * @param lamport       valeur de l'horloge logique de Lamport du philosophe au moment de l'événement.
 *                      C'est elle, et non l'heure murale, qui permet au moniteur de remettre
 *                      les événements dans l'ordre.
 * @param timestamp     heure murale (ms depuis 1970), seulement pour l'affichage : les horloges
 *                      physiques de deux machines ne sont jamais parfaitement synchronisées.
 * @param forks         fourchettes concernées (vide pour les philosophes "gâtés" de la partie 1)
 * @param strategy      stratégie d'obtention des fourchettes utilisée (spoiled, naive, token…)
 */
public record PhilosopherEvent(
        int philosopherId,
        EventType type,
        long lamport,
        long timestamp,
        List<Integer> forks,
        String strategy) {

    public PhilosopherEvent {
        // Copie défensive : un record doit rester réellement immuable.
        forks = forks == null ? List.of() : List.copyOf(forks);
    }
}
