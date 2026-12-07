package fr.philo.philosopher.token;

import fr.philo.common.LamportClock;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Partie 6 — un philosophe qui REDÉMARRE (relancé par Docker ou Kubernetes) se resynchronise avec
 * ses pairs avant de manger. Chaque test correspond à un danger observé en conditions réelles.
 */
@DisplayName("Partie 6 — réintégration d'un philosophe redémarré")
class TokenRejoinTest {

    private static final int N = 5;

    /** État d'un pair tel que renvoyé par GET /protocol/state. */
    private static TokenProtocol.State peer(int id, Request myRequest, Map<Integer, Long> held, List<Request> pending,
                                            long lamport, List<Long> lastReleased, Map<Integer, Long> known) {
        return new TokenProtocol.State(id, false, myRequest, held, pending, lamport, 0, 0, 0, 0, 0, 0, 0,
                lastReleased, known);
    }

    private static final List<Long> NOTHING_RELEASED = List.of(0L, 0L, 0L, 0L, 0L);
    private static final Map<Integer, Long> ALL_ZERO = Map.of(0, 0L, 1, 0L, 2, 0L, 3, 0L, 4, 0L);

    @Test
    @DisplayName("premier démarrage du système : les pairs ne savent rien, P2 garde son jeton initial")
    void freshStartKeepsInitialToken() {
        TokenProtocol p2 = new TokenProtocol(2, N, new LamportClock(), new TokenProtocolTest.Recorder());
        p2.rejoin(List.of(peer(1, null, Map.of(1, 0L), List.of(), 3, NOTHING_RELEASED, ALL_ZERO)));
        assertThat(p2.holds(2)).isTrue();
    }

    @Test
    @DisplayName("redémarrage : F2 a déjà circulé, P2 NE recrée PAS son jeton (sinon il y en aurait deux)")
    void restartDoesNotDuplicateToken() {
        TokenProtocol p2 = new TokenProtocol(2, N, new LamportClock(), new TokenProtocolTest.Recorder());
        // P1 détient aujourd'hui le jeton de F2, version 28.
        p2.rejoin(List.of(peer(1, null, Map.of(1, 27L, 2, 28L), List.of(), 900, NOTHING_RELEASED,
                Map.of(1, 27L, 2, 28L))));

        assertThat(p2.holds(2)).isFalse();
        // Et un vieux doublon de F2 (version ≤ 28) serait rejeté.
        p2.onToken(new Token(2, 12, 3, 950));
        assertThat(p2.holds(2)).isFalse();
    }

    @Test
    @DisplayName("redémarrage : P2 reprend sa numérotation et annule la demande de sa vie précédente")
    void restartContinuesSequenceAndCancelsOldRequest() {
        TokenProtocolTest.Recorder net = new TokenProtocolTest.Recorder();
        TokenProtocol p2 = new TokenProtocol(2, N, new LamportClock(), net);
        Request oldLife = new Request(2, 15, 400, List.of(2, 3)); // P2 est mort en ayant faim (demande n° 15)
        List<Long> released = List.of(0L, 0L, 14L, 0L, 0L);
        p2.rejoin(List.of(peer(1, null, Map.of(1, 5L), List.of(oldLife), 500, released, Map.of(2, 9L))));

        assertThat(net.releases).extracting(r -> r.seq()).containsExactly(15L); // l'ancienne demande est annulée
        p2.hungry(List.of(2, 3), () -> { });
        assertThat(net.requests.get(0).seq()).as("nouvelle demande après 15").isEqualTo(16);
        assertThat(net.requests.get(0).ts()).as("horloge resynchronisée").isGreaterThan(500);
    }

    @Test
    @DisplayName("redémarrage : P2 récupère les demandes en cours des autres et leur cède ses jetons")
    void restartLearnsActiveRequests() {
        TokenProtocolTest.Recorder net = new TokenProtocolTest.Recorder();
        TokenProtocol p2 = new TokenProtocol(2, N, new LamportClock(), net);
        Request p3Hungry = new Request(3, 4, 300, List.of(2, 3));
        p2.rejoin(List.of(peer(3, p3Hungry, Map.of(3, 0L), List.of(p3Hungry), 300, NOTHING_RELEASED, ALL_ZERO)));

        // F2 n'avait jamais circulé : P2 garde son jeton initial… et le cède aussitôt à P3 qui l'attend.
        assertThat(net.tokens).extracting(Token::fork).containsExactly(2);
        assertThat(net.tokenDestinations.get(0)[0]).isEqualTo(3);
    }

    @Test
    @DisplayName("jeton perdu : la régénération crée une version plus récente que toutes les connues")
    void regeneratedTokenWinsOverStaleCopies() {
        TokenProtocol p2 = new TokenProtocol(2, N, new LamportClock(), new TokenProtocolTest.Recorder());
        p2.rejoin(List.of(peer(1, null, Map.of(1, 0L), List.of(), 10, NOTHING_RELEASED, Map.of(2, 28L))));
        assertThat(p2.holds(2)).isFalse();

        p2.adoptToken(2, 29);
        assertThat(p2.holds(2)).isTrue();
        AtomicBoolean ate = new AtomicBoolean();
        p2.hungry(List.of(2), () -> ate.set(true));
        assertThat(ate).isTrue();
    }
}
