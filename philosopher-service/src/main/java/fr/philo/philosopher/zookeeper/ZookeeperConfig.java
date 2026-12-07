package fr.philo.philosopher.zookeeper;

import fr.philo.philosopher.config.PhilosopherProperties;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Beans de la stratégie ZooKeeper, créés uniquement si {@code philosopher.strategy=zookeeper}.
 */
@Configuration
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "zookeeper")
public class ZookeeperConfig {

    /**
     * Le client Curator : il gère la connexion à l'ensemble ZooKeeper, la session et les
     * reconnexions (ici avec un délai exponentiel : 200 ms, 400 ms, 800 ms…).
     */
    @Bean(initMethod = "start", destroyMethod = "close")
    public CuratorFramework curator(PhilosopherProperties props) {
        return CuratorFrameworkFactory.builder()
                .connectString(props.getZookeeper().getConnect())
                .sessionTimeoutMs(props.getZookeeper().getSessionTimeoutMs())
                .connectionTimeoutMs(5000)
                .retryPolicy(new ExponentialBackoffRetry(200, 10))
                .build();
    }

    @Bean
    public ZookeeperForkStrategy zookeeperForkStrategy(CuratorFramework curator, PhilosopherProperties props) {
        return new ZookeeperForkStrategy(curator, props.getId(), props.getCount());
    }
}
