package fr.philo.philosopher.token;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.moreThanOrExactly;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 4 — résilience du transport HTTP du protocole par jetons.
 * Le pair distant est un faux serveur WireMock dont on programme les pannes.
 */
@DisplayName("Partie 4 — résilience du transport HTTP (WireMock)")
class HttpTransportResilienceTest {

    private static final Request REQUEST = new Request(0, 1, 1, List.of(0, 1));
    private WireMockServer peer;
    private HttpTransport transport;

    @BeforeEach
    void setUp() {
        peer = new WireMockServer(options().dynamicPort());
        peer.start();
        // Le philosophe 0 a un seul pair : le philosophe 1, joué par WireMock.
        transport = new HttpTransport(0, List.of("http://inutilise", peer.baseUrl()), Duration.ofMillis(200));
    }

    @AfterEach
    void tearDown() {
        transport.close();
        peer.stop();
    }

    private void respondAfterFailures(String path, int failures, com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder failure) {
        String state = Scenario.STARTED;
        for (int i = 1; i <= failures; i++) {
            peer.stubFor(post(urlEqualTo(path)).inScenario("panne").whenScenarioStateIs(state)
                    .willReturn(failure).willSetStateTo("echec-" + i));
            state = "echec-" + i;
        }
        peer.stubFor(post(urlEqualTo(path)).inScenario("panne").whenScenarioStateIs(state)
                .willReturn(aResponse().withStatus(202)));
    }

    @Test
    @DisplayName("pair indisponible (503 x 3) : le message est retransmis puis livré")
    void unavailablePeer() {
        respondAfterFailures("/protocol/request", 3, aResponse().withStatus(503));

        transport.broadcastRequest(REQUEST);

        await().atMost(Duration.ofSeconds(10)).until(() -> transport.messagesSent() == 1);
        assertThat(transport.attemptsFailed()).isEqualTo(3);
        peer.verify(4, postRequestedFor(urlEqualTo("/protocol/request")));
    }

    @Test
    @DisplayName("pair lent (3 s > délai de lecture de 2 s) : timeout puis retransmission réussie")
    void slowPeer() {
        respondAfterFailures("/protocol/request", 1, aResponse().withStatus(202).withFixedDelay(3000));

        transport.broadcastRequest(REQUEST);

        await().atMost(Duration.ofSeconds(15)).until(() -> transport.messagesSent() == 1);
        assertThat(transport.attemptsFailed()).isGreaterThanOrEqualTo(1);
        peer.verify(moreThanOrExactly(2), postRequestedFor(urlEqualTo("/protocol/request")));
    }

    @Test
    @DisplayName("connexion coupée brutalement (x 2) : retransmission puis livraison")
    void connectionReset() {
        respondAfterFailures("/protocol/token", 2, aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));

        transport.sendToken(1, new Token(1, 1, 0, 3));

        await().atMost(Duration.ofSeconds(10)).until(() -> transport.messagesSent() == 1);
        assertThat(transport.attemptsFailed()).isEqualTo(2);
    }

    @Test
    @DisplayName("pair durablement en panne : le coupe-circuit s'OUVRE, puis se REFERME quand il revient")
    void circuitBreakerOpensAndCloses() {
        peer.stubFor(post(urlPathMatching("/protocol/.*")).willReturn(aResponse().withStatus(503)));

        transport.broadcastRequest(REQUEST);
        await().atMost(Duration.ofSeconds(10)).until(() -> "OPEN".equals(transport.circuitStates().get(1)));

        peer.resetAll();
        peer.stubFor(post(urlPathMatching("/protocol/.*")).willReturn(aResponse().withStatus(202)));

        await().atMost(Duration.ofSeconds(15)).until(() -> transport.messagesSent() == 1);
        assertThat(transport.circuitStates().get(1)).isIn("CLOSED", "HALF_OPEN");
    }

    @Test
    @DisplayName("vers un même pair, l'ordre d'envoi est conservé (jeton puis RELEASE)")
    void fifoPerPeer() {
        peer.stubFor(post(urlPathMatching("/protocol/.*")).willReturn(aResponse().withStatus(202)));

        transport.sendToken(1, new Token(0, 1, 0, 5));
        transport.broadcastRelease(new Release(0, 1, 6));

        await().atMost(Duration.ofSeconds(5)).until(() -> transport.messagesSent() == 2);
        assertThat(peer.getAllServeEvents()).extracting(e -> e.getRequest().getUrl())
                .containsExactly("/protocol/release", "/protocol/token"); // getAllServeEvents : du plus récent au plus ancien
    }

    @Test
    @DisplayName("refus 4xx : le message est abandonné (pas de retransmission infinie) et le canal n'est pas bloqué")
    void clientErrorIsNotRetriedForever() {
        peer.stubFor(post(urlEqualTo("/protocol/request")).willReturn(aResponse().withStatus(400)));
        peer.stubFor(post(urlEqualTo("/protocol/release")).willReturn(aResponse().withStatus(202)));

        transport.broadcastRequest(REQUEST);               // refusé
        transport.broadcastRelease(new Release(0, 1, 2));  // doit passer ensuite

        await().atMost(Duration.ofSeconds(5)).until(() -> transport.messagesSent() == 1);
        assertThat(transport.messagesRejected()).isEqualTo(1);
        peer.verify(1, postRequestedFor(urlEqualTo("/protocol/request")));
    }

    @Test
    @DisplayName("un pair mort ne bloque pas les messages destinés aux autres")
    void deadPeerDoesNotBlockOthers() {
        peer.stubFor(post(urlPathMatching("/protocol/.*")).willReturn(aResponse().withStatus(202)));
        try (HttpTransport withDeadPeer = new HttpTransport(0,
                List.of("http://inutilise", "http://localhost:1", peer.baseUrl()), Duration.ofMillis(200))) {

            withDeadPeer.broadcastRequest(REQUEST); // vers P1 (mort) et P2 (WireMock)

            await().atMost(Duration.ofSeconds(5)).until(() ->
                    peer.countRequestsMatching(postRequestedFor(urlEqualTo("/protocol/request")).build()).getCount() == 1);
        }
    }
}
