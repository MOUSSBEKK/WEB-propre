package fr.philo.it;

import fr.philo.monitor.service.MonitorModels.RecordedEvent;
import fr.philo.monitor.service.MonitorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Partie 6 — les événements passent par Kafka (broker embarqué en mode KRaft, sans ZooKeeper).
 * Scénario du TP3 : on ARRÊTE le moniteur, les philosophes continuent de publier, on le REDÉMARRE :
 * il reprend à son dernier offset validé, aucun événement n'est perdu.
 */
class Partie6KafkaIT {

    private static final int N = 3;

    @Test
    @DisplayName("événements via Kafka : aucun perdu pendant un arrêt du moniteur ; métriques Prometheus exposées")
    void kafkaEvents() throws Exception {
        EmbeddedKafkaKraftBroker kafka = new EmbeddedKafkaKraftBroker(1, 5, "philosopher-events");
        kafka.afterPropertiesSet();
        String brokers = kafka.getBrokersAsString();
        try (TestCluster cluster = new TestCluster()) {
            String[] monitorProps = {"monitor.kafka.enabled=true", "spring.kafka.bootstrap-servers=" + brokers};
            ConfigurableApplicationContext monitor1 = cluster.startMonitor(monitorProps);
            ConfigurableApplicationContext philosopher0 = null;
            for (int id = 0; id < N; id++) {
                ConfigurableApplicationContext p = cluster.startPhilosopher(id, N, "spoiled", Map.of(
                        "philosopher.events.transport", "kafka",
                        "spring.kafka.bootstrap-servers", brokers));
                philosopher0 = philosopher0 == null ? p : philosopher0;
            }

            MonitorService first = monitor1.getBean(MonitorService.class);
            await().atMost(Duration.ofSeconds(60)).until(() ->
                    first.snapshot().philosopherCount() == N && first.snapshot().totalMeals() >= 2 * N);

            // 1. Le moniteur s'arrête ; on note le dernier événement traité de chaque philosophe.
            monitor1.close();
            Map<Integer, Long> lastSeen = new HashMap<>();
            for (int id = 0; id < N; id++) {
                List<RecordedEvent> h = first.history(id, Integer.MAX_VALUE);
                lastSeen.put(id, h.get(h.size() - 1).event().lamport());
            }
            Thread.sleep(1500); // les philosophes continuent de publier dans Kafka

            // 2. Il redémarre (même groupe de consommateurs) : il reprend là où il s'était arrêté.
            ConfigurableApplicationContext monitor2 = cluster.startMonitor(monitorProps);
            MonitorService second = monitor2.getBean(MonitorService.class);
            await().atMost(Duration.ofSeconds(60)).until(() -> second.snapshot().philosopherCount() == N);
            for (int id = 0; id < N; id++) {
                long firstAfterRestart = second.history(id, Integer.MAX_VALUE).get(0).event().lamport();
                // En partie 1, chaque événement d'un philosophe incrémente son horloge de 1 :
                // reprendre à "dernier + 1" (ou avant, en cas de relecture) prouve qu'aucun événement n'est perdu.
                assertThat(firstAfterRestart).as("P" + id + " : reprise sans trou").isLessThanOrEqualTo(lastSeen.get(id) + 1);
            }

            // 3. Les métriques sont exposées pour Prometheus.
            String philosopherMetrics = RestClient.create(TestCluster.url(philosopher0)).get()
                    .uri("/actuator/prometheus").retrieve().body(String.class);
            assertThat(philosopherMetrics).contains("philosopher_meals_total", "philosopher_wait_seconds");
            String monitorMetrics = RestClient.create(TestCluster.url(monitor2)).get()
                    .uri("/actuator/prometheus").retrieve().body(String.class);
            assertThat(monitorMetrics).contains("monitor_jain_index", "monitor_anomalies");
            String health = RestClient.create(TestCluster.url(monitor2)).get()
                    .uri("/actuator/health/readiness").retrieve().body(String.class);
            assertThat(health).contains("UP");
        } finally {
            kafka.destroy();
        }
    }
}
