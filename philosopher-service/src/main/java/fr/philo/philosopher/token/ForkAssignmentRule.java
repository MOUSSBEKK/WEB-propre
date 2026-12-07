package fr.philo.philosopher.token;

import fr.philo.common.Forks;

import java.util.List;
import java.util.Random;

/**
 * Règle d'attribution automatique des deux fourchettes d'un philosophe demandeur (partie 3.3).
 *
 * <p>Le sujet laisse cette règle libre ("deux fourchettes quelconques"). Le protocole fonctionne
 * pour N'IMPORTE QUELLE paire, ce que les tests vérifient avec les deux règles ci-dessous.
 */
public interface ForkAssignmentRule {

    List<Integer> forksFor(int philosopher);

    String name();

    /** Règle de la table ronde : Fi et F(i+1) mod N. Reproductible, comparable aux parties 2 et 3. */
    static ForkAssignmentRule ring(int count) {
        return new ForkAssignmentRule() {
            @Override
            public List<Integer> forksFor(int philosopher) {
                return Forks.ringPair(philosopher, count);
            }

            @Override
            public String name() {
                return "ring";
            }
        };
    }

    /** Deux fourchettes distinctes tirées au hasard à chaque repas : "sans contrainte de voisinage". */
    static ForkAssignmentRule random(int count, Random random) {
        return new ForkAssignmentRule() {
            @Override
            public List<Integer> forksFor(int philosopher) {
                int a = random.nextInt(count);
                int b = random.nextInt(count - 1);
                if (b >= a) {
                    b++;
                }
                return a < b ? List.of(a, b) : List.of(b, a);
            }

            @Override
            public String name() {
                return "random";
            }
        };
    }
}
