package fr.philo.philosopher.token;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.philo.common.LamportClock;
import fr.philo.philosopher.config.PhilosopherProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Random;

/**
 * Beans du protocole par jetons, créés uniquement si {@code philosopher.strategy=token}.
 */
@Configuration
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "token")
public class TokenConfig {

    @Bean(destroyMethod = "close")
    public HttpTransport httpTransport(PhilosopherProperties props) {
        return new HttpTransport(props.getId(), props.resolvePeerUrls(),
                Duration.ofMillis(props.getToken().getMaxBackoffMs()));
    }

    /** L'horloge de Lamport est PARTAGÉE avec la boucle : les événements du moniteur deviennent causaux. */
    @Bean(destroyMethod = "close")
    public ProtocolActor protocolActor(PhilosopherProperties props, LamportClock clock, HttpTransport transport) {
        return new ProtocolActor(props.getId(), props.getCount(), clock, transport);
    }

    /** Accès à l'état des pairs : réintégration après redémarrage et régénération d'un jeton perdu. */
    @Bean
    public PeerStates peerStates(PhilosopherProperties props, ObjectMapper mapper) {
        return new PeerStates(props.getId(), props.resolvePeerUrls(), mapper);
    }

    @Bean
    public ForkAssignmentRule forkAssignmentRule(PhilosopherProperties props, Random random) {
        return switch (props.getToken().getForkRule()) {
            case "ring" -> ForkAssignmentRule.ring(props.getCount());
            case "random" -> ForkAssignmentRule.random(props.getCount(), random);
            default -> throw new IllegalArgumentException("Règle inconnue : " + props.getToken().getForkRule());
        };
    }
}
