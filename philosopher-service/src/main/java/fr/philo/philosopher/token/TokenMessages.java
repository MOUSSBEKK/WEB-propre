package fr.philo.philosopher.token;

import java.util.Comparator;
import java.util.List;

/**
 * Les trois messages du protocole par jetons (partie 3.3), échangés en HTTP entre philosophes.
 */
public final class TokenMessages {

    private TokenMessages() {
    }

    /**
     * "J'ai faim" : diffusé à TOUS les autres philosophes.
     *
     * @param from  identifiant du demandeur
     * @param seq   numéro de la demande chez ce philosophe (1, 2, 3…) : identifie la demande de façon
     *              unique avec {@code from}, ce qui rend les retransmissions inoffensives
     * @param ts    horodatage de Lamport de la demande : définit sa PRIORITÉ (plus petit = plus ancien)
     * @param forks les fourchettes voulues, choisies par la règle d'attribution
     */
    public record Request(int from, long seq, long ts, List<Integer> forks) {
        public Request {
            forks = forks.stream().sorted().toList();
        }
    }

    /**
     * Transfert du jeton d'une fourchette : posséder le jeton = avoir le droit exclusif de l'utiliser.
     *
     * @param version incrémentée à chaque transfert ; un jeton reçu avec une version déjà vue est un
     *                DOUBLON (retransmission) et il est ignoré. C'est ce qui empêche une retransmission
     *                de "dupliquer" une fourchette.
     */
    public record Token(int fork, long version, int from, long ts, List<Long> released) {

        /**
         * @param released ce que l'expéditeur sait des demandes TERMINÉES ({@code lastReleasedSeq}).
         *                 Le jeton transporte cette connaissance : le destinataire oublie aussitôt les
         *                 demandes périmées dont le RELEASE ne lui est pas encore parvenu. Sans cela, des
         *                 jetons peuvent tourner sans fin entre des demandes périmées (correctif issu de la
         *                 relecture indépendante).
         */
        public Token {
            released = released == null ? List.of() : List.copyOf(released);
        }

        /** Jeton sans information de RELEASE (tests, compatibilité). */
        public Token(int fork, long version, int from, long ts) {
            this(fork, version, from, ts, List.of());
        }
    }

    /** "J'ai fini de manger" : diffusé à tous pour qu'ils oublient la demande {@code (from, seq)}. */
    public record Release(int from, long seq, long ts) {
    }

    /**
     * Ordre de priorité entre demandes : horloge de Lamport, puis identifiant pour départager.
     * C'est un ORDRE TOTAL, identique sur tous les philosophes : tout le monde est d'accord sur
     * "qui est le plus ancien", sans se concerter.
     */
    public static final Comparator<Request> PRIORITY = Comparator.comparingLong(Request::ts)
            .thenComparingInt(Request::from)
            .thenComparingLong(Request::seq);
}
