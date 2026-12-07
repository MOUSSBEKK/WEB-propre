package fr.philo.common;

import java.util.List;

/**
 * Règle classique d'attribution des fourchettes autour d'une table ronde de N places.
 *
 * <p>Le philosophe i a la fourchette i à sa gauche et la fourchette (i + 1) mod N à sa droite.
 * Les deux fourchettes sont renvoyées triées par numéro croissant : prendre toujours la plus petite
 * en premier est la règle de Havender qui empêche l'attente circulaire (utile en partie 3.4).
 */
public final class Forks {

    private Forks() {
    }

    public static int left(int philosopher, int count) {
        check(philosopher, count);
        return philosopher;
    }

    public static int right(int philosopher, int count) {
        check(philosopher, count);
        return (philosopher + 1) % count;
    }

    /** Les deux fourchettes du philosophe, triées par numéro croissant. */
    public static List<Integer> ringPair(int philosopher, int count) {
        int a = left(philosopher, count);
        int b = right(philosopher, count);
        return a < b ? List.of(a, b) : List.of(b, a);
    }

    private static void check(int philosopher, int count) {
        if (count < 2) {
            throw new IllegalArgumentException("Il faut au moins 2 philosophes (et donc 2 fourchettes)");
        }
        if (philosopher < 0 || philosopher >= count) {
            throw new IllegalArgumentException("Philosophe " + philosopher + " hors de [0, " + count + "[");
        }
    }
}
