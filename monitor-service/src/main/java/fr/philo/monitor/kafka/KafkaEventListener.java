package fr.philo.monitor.kafka;

import fr.philo.common.PhilosopherEvent;
import fr.philo.monitor.service.MonitorService;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Partie 6 — le moniteur CONSOMME les événements du topic Kafka {@code philosopher-events}
 * (en plus de l'API HTTP, toujours disponible). Actif si {@code monitor.kafka.enabled=true}.
 *
 * <p>Groupe de consommateurs {@code monitor} : si on lance deux moniteurs dans le même groupe,
 * Kafka leur RÉPARTIT les partitions (partage de charge) ; dans deux groupes différents, chacun
 * reçoit TOUS les messages (diffusion). C'est la question du TP3 sur les groupes.
 *
 * <p>Après un arrêt, le moniteur reprend à son dernier offset validé : les événements produits
 * pendant l'arrêt ne sont pas perdus.
 */
@Configuration
@ConditionalOnProperty(name = "monitor.kafka.enabled", havingValue = "true")
public class KafkaEventListener {

    private final MonitorService monitor;

    public KafkaEventListener(MonitorService monitor) {
        this.monitor = monitor;
    }

    @KafkaListener(topics = "${monitor.kafka.topic}", groupId = "${monitor.kafka.group}")
    public void onEvent(PhilosopherEvent event) {
        monitor.record(event);
    }

    /**
     * Création du topic au démarrage : 5 partitions (la clé = identifiant du philosophe répartit
     * les philosophes entre partitions), 1 réplique (un seul broker en développement).
     */
    @Bean
    public NewTopic philosopherEventsTopic(@Value("${monitor.kafka.topic}") String topic,
                                           @Value("${monitor.kafka.partitions}") int partitions) {
        return TopicBuilder.name(topic).partitions(partitions).replicas(1).build();
    }
}
