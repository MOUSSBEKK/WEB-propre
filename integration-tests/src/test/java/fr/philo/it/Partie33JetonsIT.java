package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.MonitorSnapshot;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import fr.philo.philosopher.token.ProtocolActor;
import fr.philo.philosopher.token.TokenProtocol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 3.3 — 5 vrais microservices philosophes, SANS superviseur, qui échangent leurs jetons
 * par HTTP. Le moniteur vérifie qu'aucune fourchette n'est utilisée par deux philosophes à la fois.
 */
class Partie33JetonsIT {

    private static final int N = 5;
    private static final int MEALS = 6;

    @ParameterizedTest(name = "règle d''attribution = {0}")
    @ValueSource(strings = {"ring", "random"})
    @DisplayName("5 philosophes sans superviseur : tous mangent, aucune violation d'exclusion mutuelle")
    void tokenProtocolOverHttp(String forkRule) throws IOException {
        // Chaque philosophe doit connaître l'URL de tous les autres AVANT de démarrer.
        List<Integer> ports = freePorts(N);
        String peers = String.join(",", ports.stream().map(p -> "http://localhost:" + p).toList());

        try (TestCluster cluster = new TestCluster()) {
            cluster.startMonitor();
            List<ConfigurableApplicationContext> philosophers = new ArrayList<>();
            for (int id = 0; id < N; id++) {
                philosophers.add(cluster.startPhilosopher(id, N, "token", Map.of(
                        "server.port", String.valueOf(ports.get(id)),
                        "philosopher.peers", peers,
                        "philosopher.token.fork-rule", forkRule,
                        "philosopher.meals", String.valueOf(MEALS))));
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> {
                MonitorSnapshot s = cluster.monitor().snapshot();
                return s.philosopherCount() == N && s.philosophers().stream().allMatch(p -> p.meals() == MEALS);
            });

            MonitorSnapshot s = cluster.monitor().snapshot();
            assertThat(s.anomalyCounts()).as("anomalies vues par le moniteur").isEmpty();
            assertThat(s.philosophers()).extracting(PhilosopherStatus::strategy).containsOnly("token");

            // Chaque protocole a bien fait ses repas et diffusé ses demandes.
            for (ConfigurableApplicationContext philosopher : philosophers) {
                TokenProtocol.State state = philosopher.getBean(ProtocolActor.class).state();
                assertThat(state.meals()).isEqualTo(MEALS);
                assertThat(state.requestsBroadcast()).isEqualTo(MEALS);
            }
        }
    }

    /** Réserve des ports libres (on ouvre puis referme une socket sur le port 0). */
    static List<Integer> freePorts(int count) throws IOException {
        List<ServerSocket> sockets = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                sockets.add(new ServerSocket(0));
            }
            return sockets.stream().map(ServerSocket::getLocalPort).toList();
        } finally {
            for (ServerSocket socket : sockets) {
                socket.close();
            }
        }
    }
}
