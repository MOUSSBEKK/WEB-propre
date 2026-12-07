package fr.philo.philosopher.events;

import fr.philo.common.PhilosopherEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Partie 6 — publication des événements dans Kafka, topic {@code philosopher-events}.
 *
 * <p>Pourquoi Kafka plutôt qu'HTTP ?
 * <ul>
 *   <li><b>Asynchrone et découplé</b> : le philosophe ne connaît pas le moniteur, il publie dans un topic.</li>
 *   <li><b>Pas de perte si le moniteur est arrêté</b> : les messages restent dans Kafka et le moniteur
 *       reprend à son dernier offset à son redémarrage (question du TP3).</li>
 *   <li><b>Plusieurs consommateurs</b> possibles (moniteur, statistiques…) sans toucher au philosophe.</li>
 * </ul>
 *
 * <p><b>Clé du message = identifiant du philosophe</b> : Kafka range tous les messages d'une même clé
 * dans la même partition, où l'ordre est garanti. Les événements d'un philosophe arrivent donc au
 * moniteur dans l'ordre où ils ont été produits.
 */
public class KafkaEventPublisher implements EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventPublisher.class);

    private final KafkaTemplate<String, PhilosopherEvent> template;
    private final String topic;

    public KafkaEventPublisher(KafkaTemplate<String, PhilosopherEvent> template, String topic) {
        this.template = template;
        this.topic = topic;
    }

    @Override
    public void publish(PhilosopherEvent event) {
        template.send(topic, String.valueOf(event.philosopherId()), event)
                .whenComplete((result, error) -> {
                    if (error != null) {
                        log.warn("Événement {} non publié dans Kafka : {}", event.type(), error.getMessage());
                    }
                });
    }
}
