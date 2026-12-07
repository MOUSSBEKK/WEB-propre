package fr.philo.monitor;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Le moniteur : reçoit les événements des philosophes, reconstruit l'historique grâce aux horloges
 * de Lamport et affiche un tableau de bord sur {@code http://localhost:8080/}.
 *
 * <p>Son fichier de configuration s'appelle {@code monitor.yml} (voir {@code PhilosopherApplication}).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MonitorApplication {

    public static final String CONFIG_NAME = "spring.config.name=monitor";

    public static void main(String[] args) {
        new SpringApplicationBuilder(MonitorApplication.class)
                .properties(CONFIG_NAME)
                .run(args);
    }
}
