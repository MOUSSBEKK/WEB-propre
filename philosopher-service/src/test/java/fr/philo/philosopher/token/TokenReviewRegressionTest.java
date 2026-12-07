package fr.philo.philosopher.token;

import fr.philo.common.LamportClock;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests de non-régression issus de la <b>relecture indépendante</b> du protocole (exploration
 * exhaustive et aléatoire du code). Chaque test rejoue un contre-exemple trouvé par la relecture.
 */
@DisplayName("Partie 3.3 — non-régression des défauts trouvés par la relecture")
class TokenReviewRegressionTest {

    /** Réseau à canaux FIFO par couple (expéditeur, destinataire), livrés à la main, message par message. */
    static final class ManualNetwork {
        final int n;
        final TokenProtocol[] p;
        final Map<String, Deque<Object>> channels = new HashMap<>();
        long tokenMessages;

        ManualNetwork(int n) {
            this.n = n;
            this.p = new TokenProtocol[n];
            for (int i = 0; i < n; i++) {
                int self = i;
                p[i] = new TokenProtocol(i, n, new LamportClock(), new Transport() {
                    public void broadcastRequest(Request r) {
                        for (int j = 0; j < n; j++) if (j != self) channel(self, j).add(r);
                    }

                    public void sendToken(int to, Token t) {
                        tokenMessages++;
                        channel(self, to).add(t);
                    }

                    public void broadcastRelease(Release r) {
                        for (int j = 0; j < n; j++) if (j != self) channel(self, j).add(r);
                    }
                });
            }
        }

        Deque<Object> channel(int from, int to) {
            return channels.computeIfAbsent(from + ">" + to, k -> new ArrayDeque<>());
        }

        /** Livre le message en tête du canal from → to (s'il y en a un). */
        boolean step(int from, int to) {
            Object m = channel(from, to).poll();
            if (m == null) {
                return false;
            }
            if (m instanceof Request r) p[to].onRequest(r);
            else if (m instanceof Token t) p[to].onToken(t);
            else p[to].onRelease((Release) m);
            return true;
        }
    }

    @Test
    @DisplayName("circulation sans fin : deux RELEASE bloqués ne doivent pas faire tourner les jetons indéfiniment")
    void noEndlessTokenCirculationBehindStaleRequests() {
        ManualNetwork net = new ManualNetwork(3);
        AtomicBoolean p0Ate = new AtomicBoolean();
        List<Integer> forks = List.of(1, 2);

        // Trace trouvée par la relecture (tout le monde veut F1 et F2).
        net.p[2].hungry(forks, () -> { });
        net.step(2, 1);                 // P1 cède F1 à P2
        net.step(2, 0);                 // P0 mémorise la demande de P2
        net.step(1, 2);                 // P2 reçoit F1 et mange
        net.p[2].done();                // RELEASE(P2) vers P0 et P1
        net.step(2, 1);                 // … arrive chez P1 ; le canal 2→0 reste BLOQUÉ
        net.p[1].hungry(forks, () -> { });
        net.step(1, 2);                 // P2 cède F1 et F2 à P1
        net.step(2, 1);
        net.step(2, 1);                 // P1 mange
        net.step(1, 0);                 // P0 mémorise la demande de P1
        net.p[1].done();                // RELEASE(P1) vers P0 et P2
        net.step(1, 0);                 // … arrive chez P0 ; le canal 1→2 reste BLOQUÉ
        net.p[0].hungry(forks, () -> p0Ate.set(true)); // P0 a une demande périmée de P2 dans sa file
        net.step(0, 2);                 // P2 a une demande périmée de P1 dans sa file
        net.step(0, 1);                 // P1 envoie F1 et F2 à P0

        // On ne sert QUE les canaux 1→0, 0→2 et 2→1 (les deux RELEASE restent bloqués).
        // Avant le correctif : les jetons tournaient P0 → P2 → P1 → P0… sans jamais que P0 mange.
        for (int lap = 0; lap < 100 && !p0Ate.get(); lap++) {
            net.step(1, 0);
            net.step(0, 2);
            net.step(2, 1);
        }
        assertThat(p0Ate).as("P0, seul affamé, mange malgré les RELEASE bloqués").isTrue();
        assertThat(net.tokenMessages).as("pas de circulation sans fin").isLessThan(20);
    }

    @Test
    @DisplayName("arrêt pendant l'attente : la demande est retirée et les autres sont prévenus")
    void cancelWhileHungry() {
        TokenProtocolTest.Recorder recorder = new TokenProtocolTest.Recorder();
        TokenProtocol p1 = new TokenProtocol(1, 5, new LamportClock(), recorder);
        p1.hungry(List.of(1, 2), () -> { });

        p1.cancel();

        assertThat(recorder.releases).extracting(Release::seq).containsExactly(1L);
        assertThat(p1.state().pending()).isEmpty();
        // Il peut avoir faim à nouveau (avant le correctif : IllegalStateException et blocage).
        p1.hungry(List.of(1, 2), () -> { });
        assertThat(recorder.requests).extracting(Request::seq).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("arrêt pendant le repas : les jetons sont rendus comme après un repas normal")
    void cancelWhileEating() {
        TokenProtocolTest.Recorder recorder = new TokenProtocolTest.Recorder();
        TokenProtocol p1 = new TokenProtocol(1, 5, new LamportClock(), recorder);
        AtomicBoolean ate = new AtomicBoolean();
        p1.hungry(List.of(1, 2), () -> ate.set(true));
        p1.onToken(new Token(2, 1, 2, 3));
        assertThat(ate).isTrue();
        p1.onRequest(new Request(0, 1, 9, List.of(0, 1))); // P0 attend F1

        p1.cancel();

        assertThat(p1.isEating()).isFalse();
        assertThat(recorder.tokens).extracting(Token::fork).containsExactly(1); // F1 part chez P0
    }

    @Test
    @DisplayName("un jeton transporte les RELEASE connus de son expéditeur, même s'il est un doublon")
    void tokenCarriesReleaseKnowledge() {
        TokenProtocol p0 = new TokenProtocol(0, 3, new LamportClock(), new TokenProtocolTest.Recorder());
        p0.onRequest(new Request(2, 1, 1, List.of(1, 2)));        // demande de P2 (déjà terminée ailleurs)
        assertThat(p0.state().pending()).hasSize(1);

        p0.onToken(new Token(1, 0, 1, 5, List.of(0L, 0L, 1L)));  // doublon (version 0), mais il sait que P2#1 est fini
        assertThat(p0.state().pending()).as("demande périmée oubliée").isEmpty();
    }
}
