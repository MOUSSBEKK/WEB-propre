package fr.philo.philosopher.config;

import fr.philo.common.LamportClock;
import fr.philo.common.PhilosopherEvent;
import fr.philo.philosopher.events.EventPublisher;
import fr.philo.philosopher.events.HttpEventPublisher;
import fr.philo.philosopher.events.KafkaEventPublisher;
import fr.philo.philosopher.events.MeteredEventPublisher;
import fr.philo.philosopher.events.NoopEventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.context.annotation.Configuration;

import java.util.Random;

/**
 * Beans partagés du philosophe.
 */
@Configuration
public class PhilosopherConfig {

    /**
     * UNE seule horloge de Lamport par philosophe, partagée par la boucle (événements locaux)
     * et, à partir de la partie 3.3, par le protocole (envoi et réception de messages).
     */
    @Bean
    public LamportClock lamportClock() {
        // Valeur initiale = heure de démarrage (ms). Lamport n'impose que la croissance : partir d'une
        // grande valeur est permis. Ainsi, un philosophe REDÉMARRÉ ne repart pas de 0, ses événements
        // restent postérieurs aux précédents et ses demandes ne deviennent pas artificiellement "anciennes".
        return new LamportClock(System.currentTimeMillis());
    }

    /** Générateur aléatoire des durées ; une graine fixe rend les exécutions reproductibles. */
    @Bean
    public Random random(PhilosopherProperties props) {
        return props.getSeed() == null ? new Random() : new Random(props.getSeed() + props.getId());
    }

    /**
     * Transport des événements, choisi par {@code philosopher.events.transport} :
     * {@code http} (partie 1, défaut), {@code kafka} (partie 6) ou {@code none}.
     * Dans tous les cas, il est décoré par {@link MeteredEventPublisher} (métriques).
     */
    @Bean(destroyMethod = "close")
    public EventPublisher eventPublisher(PhilosopherProperties props,
                                         ObjectProvider<KafkaTemplate<String, PhilosopherEvent>> kafka,
                                         ObjectProvider<MeterRegistry> registry) {
        String url = props.getMonitorUrl();
        EventPublisher transport = switch (props.getEvents().getTransport()) {
            case "kafka" -> new KafkaEventPublisher(kafka.getObject(), props.getEvents().getTopic());
            case "none" -> new NoopEventPublisher();
            default -> url == null || url.isBlank() ? new NoopEventPublisher() : new HttpEventPublisher(url);
        };
        MeterRegistry meters = registry.getIfAvailable();
        return meters == null ? transport : new MeteredEventPublisher(transport, meters);
    }
}
