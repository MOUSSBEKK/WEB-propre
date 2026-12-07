package fr.philo.supervisor;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Le superviseur ("maître d'hôtel") : il connaît l'état de chaque fourchette et répond aux
 * demandes des philosophes. Configuration : {@code supervisor.yml}.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SupervisorApplication {

    public static final String CONFIG_NAME = "spring.config.name=supervisor";

    public static void main(String[] args) {
        new SpringApplicationBuilder(SupervisorApplication.class)
                .properties(CONFIG_NAME)
                .run(args);
    }
}
