package fr.philo.supervisor.table;

import fr.philo.supervisor.SupervisorProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Choisit l'implémentation de la table selon {@code supervisor.mode}. */
@Configuration
public class ForkTableConfig {

    @Bean
    public ForkTable forkTable(SupervisorProperties props) {
        return switch (props.getMode()) {
            case "naive" -> new NaiveForkTable(props.getForks(), props.getRaceWindowMs());
            case "locked" -> new LockedForkTable(props.getForks(), props.isFair(), props.getWaitingTtlMs(),
                    props.getRaceWindowMs());
            default -> throw new IllegalArgumentException("supervisor.mode inconnu : " + props.getMode());
        };
    }
}
