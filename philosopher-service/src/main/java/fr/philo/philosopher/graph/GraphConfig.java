package fr.philo.philosopher.graph;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Beans du calcul distribué (partie 5) : tout philosophe peut être Master ou Worker. */
@Configuration
public class GraphConfig {

    @Bean
    public WorkerClient workerClient() {
        return new WorkerClient();
    }

    @Bean(destroyMethod = "close")
    public MasterService masterService(WorkerClient client) {
        return new MasterService(client);
    }
}
