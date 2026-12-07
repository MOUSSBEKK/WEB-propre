package fr.philo.philosopher.token;

import fr.philo.common.LamportClock;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests unitaires du protocole : on injecte des messages à la main et on vérifie les décisions.
 * Aucun réseau, aucun thread : le protocole est une simple machine à états.
 */
@DisplayName("Partie 3.3 — règles du protocole par jetons")
class TokenProtocolTest {

    /** Faux transport qui enregistre ce que le protocole envoie. */
    static final class Recorder implements Transport {
        final List<Request> requests = new ArrayList<>();
        final List<int[]> tokenDestinations = new ArrayList<>();
        final List<Token> tokens = new ArrayList<>();
        final List<Release> releases = new ArrayList<>();

        @Override
        public void broadcastRequest(Request request) {
            requests.add(request);
        }

        @Override
        public void sendToken(int to, Token token) {
            tokenDestinations.add(new int[]{to, token.fork()});
            tokens.add(token);
        }

        @Override
        public void broadcastRelease(Release release) {
            releases.add(release);
        }
    }

    private Recorder net;
    private LamportClock clock;
    private TokenProtocol p1;
    private AtomicBoolean canEat;

    @BeforeEach
    void setUp() {
        net = new Recorder();
        clock = new LamportClock();
        p1 = new TokenProtocol(1, 5, clock, net); // le philosophe P1 d'une table de 5
        canEat = new AtomicBoolean();
    }

    @Test
    @DisplayName("état initial : Pi ne détient que le jeton de Fi")
    void initialState() {
        assertThat(p1.holds(1)).isTrue();
        assertThat(p1.holds(2)).isFalse();
        assertThat(p1.state().heldTokens()).containsOnlyKeys(1);
    }

    @Test
    @DisplayName("règle 1 : avoir faim diffuse une demande horodatée par l'horloge de Lamport")
    void hungryBroadcastsRequest() {
        p1.hungry(List.of(1, 2), () -> canEat.set(true));

        assertThat(net.requests).containsExactly(new Request(1, 1, 1, List.of(1, 2)));
        assertThat(canEat).as("il lui manque le jeton de F2").isFalse();
    }

    @Test
    @DisplayName("règle 4 : il mange dès qu'il détient tous ses jetons")
    void eatsWhenAllTokensArrive() {
        p1.hungry(List.of(1, 2), () -> canEat.set(true));
        p1.onToken(new Token(2, 1, 2, 5));

        assertThat(canEat).isTrue();
        assertThat(p1.isEating()).isTrue();
        assertThat(clock.current()).as("max(1, 5) + 1").isEqualTo(6);
    }

    @Test
    @DisplayName("règle 3 : un philosophe qui pense cède immédiatement son jeton à un demandeur")
    void thinkingPhilosopherGivesToken() {
        p1.onRequest(new Request(0, 1, 3, List.of(0, 1)));

        assertThat(net.tokens).containsExactly(new Token(1, 1, 1, 5, List.of(0L, 0L, 0L, 0L, 0L)));
        assertThat(net.tokenDestinations.get(0)[0]).isZero();
        assertThat(p1.holds(1)).isFalse();
    }

    @Test
    @DisplayName("règle 3 : un affamé garde son jeton face à une demande PLUS RÉCENTE")
    void keepsTokenAgainstYoungerRequest() {
        p1.hungry(List.of(1, 2), () -> canEat.set(true));      // ts = 1
        p1.onRequest(new Request(0, 1, 7, List.of(0, 1)));      // ts = 7 : plus jeune

        assertThat(net.tokens).isEmpty();
        assertThat(p1.holds(1)).isTrue();
    }

    @Test
    @DisplayName("règle 3 : un affamé CÈDE son jeton à une demande PLUS ANCIENNE (préemption)")
    void yieldsToOlderRequest() {
        p1.hungry(List.of(1, 2), () -> canEat.set(true));      // (ts 1, P1)
        p1.onRequest(new Request(0, 1, 1, List.of(0, 1)));      // (ts 1, P0) : égalité, P0 < P1 → plus ancien

        assertThat(net.tokens).extracting(Token::fork).containsExactly(1);
        assertThat(p1.state().preemptions()).isEqualTo(1);
        assertThat(canEat).isFalse();
    }

    @Test
    @DisplayName("un mangeur garde ses jetons jusqu'à la fin du repas, puis les cède et diffuse RELEASE")
    void eatingPhilosopherKeepsTokensUntilDone() {
        p1.hungry(List.of(1, 2), () -> canEat.set(true));
        p1.onToken(new Token(2, 1, 2, 2));
        assertThat(p1.isEating()).isTrue();

        p1.onRequest(new Request(2, 1, 0, List.of(2, 3)));      // plus ancien, mais P1 mange
        assertThat(net.tokens).isEmpty();

        p1.done();
        assertThat(net.releases).extracting(Release::seq).containsExactly(1L);
        assertThat(net.tokens).extracting(Token::fork).containsExactly(2);
        assertThat(net.tokenDestinations.get(0)[0]).isEqualTo(2);
        assertThat(p1.state().meals()).isEqualTo(1);
    }

    @Test
    @DisplayName("un jeton reçu en double (retransmission) est ignoré et ne « ressuscite » pas une fourchette")
    void duplicateTokenIsIgnored() {
        p1.onToken(new Token(2, 1, 2, 1));                     // F2 version 1
        p1.onRequest(new Request(3, 1, 9, List.of(2, 3)));      // P1 pense : il passe F2 à P3 (version 2)
        assertThat(p1.holds(2)).isFalse();

        p1.onToken(new Token(2, 1, 2, 1));                     // doublon tardif de la version 1
        assertThat(p1.holds(2)).as("le doublon ne recrée pas la fourchette").isFalse();
        assertThat(p1.state().duplicatesIgnored()).isEqualTo(1);
    }

    @Test
    @DisplayName("une demande retransmise après son RELEASE est ignorée")
    void staleRequestAfterReleaseIsIgnored() {
        p1.onRelease(new Release(0, 1, 4));
        p1.onRequest(new Request(0, 1, 3, List.of(0, 1)));

        assertThat(p1.state().pending()).isEmpty();
        assertThat(net.tokens).isEmpty();
    }

    @Test
    @DisplayName("une demande plus récente d'un même philosophe remplace l'ancienne (RELEASE perdu)")
    void newerRequestReplacesOlder() {
        p1.hungry(List.of(1, 2), () -> canEat.set(true));      // P1 garde F1 face aux plus jeunes
        p1.onRequest(new Request(0, 1, 5, List.of(0, 1)));
        p1.onRequest(new Request(0, 2, 9, List.of(0, 1)));

        assertThat(p1.state().pending()).extracting(Request::from, Request::seq)
                .contains(org.assertj.core.groups.Tuple.tuple(0, 2L))
                .doesNotContain(org.assertj.core.groups.Tuple.tuple(0, 1L));
    }

    @Test
    @DisplayName("on ne peut pas avoir faim deux fois sans avoir mangé")
    void cannotBeHungryTwice() {
        p1.hungry(List.of(1, 2), () -> { });
        assertThatThrownBy(() -> p1.hungry(List.of(1, 2), () -> { })).isInstanceOf(IllegalStateException.class);
    }
}
