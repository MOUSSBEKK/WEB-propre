package fr.philo.philosopher;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Point d'entrée d'UN philosophe.
 *
 * <p>Le fichier de configuration s'appelle {@code philosopher.yml} (et non {@code application.yml})
 * grâce à {@code spring.config.name}. Ainsi, quand les tests d'intégration démarrent un moniteur
 * et plusieurs philosophes dans la même JVM, chaque service lit SON fichier.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PhilosopherApplication {

    public static final String CONFIG_NAME = "spring.config.name=philosopher";

    public static void main(String[] args) {
        new SpringApplicationBuilder(PhilosopherApplication.class)
                .properties(CONFIG_NAME)
                .run(args);
    }
}
