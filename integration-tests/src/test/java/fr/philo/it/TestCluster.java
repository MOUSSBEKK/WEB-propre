package fr.philo.it;

import fr.philo.monitor.MonitorApplication;
import fr.philo.monitor.service.MonitorService;
import fr.philo.philosopher.PhilosopherApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Petit "cluster" de test : démarre de VRAIS microservices Spring Boot (avec leur serveur Tomcat
 * sur un port aléatoire) dans la JVM de test, puis les arrête tous à la fin ({@code try-with-resources}).
 *
 * <p>Chaque service est un contexte Spring indépendant, exactement comme s'il tournait dans
 * un processus séparé : ils ne communiquent que par HTTP.
 */
public class TestCluster implements AutoCloseable {

    /** Durées très courtes pour que les tests soient rapides. */
    public static final Map<String, String> FAST = Map.of(
            "philosopher.think-min-ms", "10",
            "philosopher.think-max-ms", "40",
            "philosopher.eat-min-ms", "10",
            "philosopher.eat-max-ms", "40");

    private final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    private ConfigurableApplicationContext monitor;

    public ConfigurableApplicationContext startMonitor(String... properties) {
        monitor = start(MonitorApplication.class, MonitorApplication.CONFIG_NAME, properties);
        return monitor;
    }

    public ConfigurableApplicationContext startPhilosopher(int id, int count, String strategy,
                                                           Map<String, String> extra) {
        Map<String, String> props = new LinkedHashMap<>(FAST);
        props.put("philosopher.id", String.valueOf(id));
        props.put("philosopher.count", String.valueOf(count));
        props.put("philosopher.strategy", strategy);
        props.put("philosopher.monitor-url", monitor == null ? "" : url(monitor));
        props.putAll(extra);
        String[] array = props.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toArray(String[]::new);
        return start(PhilosopherApplication.class, PhilosopherApplication.CONFIG_NAME, array);
    }

    /**
     * Les réglages sont passés comme arguments de ligne de commande ({@code --clé=valeur}) : ils sont
     * PRIORITAIRES sur le fichier .yml du service. (Passés en "propriétés par défaut", ils seraient
     * écrasés par le .yml, par exemple server.port=8081.)
     */
    public ConfigurableApplicationContext start(Class<?> application, String configName, String... properties) {
        // Une Map : une propriété passée explicitement REMPLACE la valeur par défaut
        // (deux arguments --server.port seraient fusionnés en "0,8081" par Spring).
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("server.port", "0");
        settings.put("spring.main.banner-mode", "off");
        for (String p : properties) {
            int eq = p.indexOf('=');
            settings.put(p.substring(0, eq), p.substring(eq + 1));
        }
        String[] args = settings.entrySet().stream()
                .map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toArray(String[]::new);
        ConfigurableApplicationContext context = new SpringApplicationBuilder(application)
                .properties(configName)
                .run(args);
        contexts.add(context);
        return context;
    }

    public MonitorService monitor() {
        return monitor.getBean(MonitorService.class);
    }

    public static String url(ConfigurableApplicationContext context) {
        return "http://localhost:" + context.getEnvironment().getProperty("local.server.port");
    }

    @Override
    public void close() {
        List<ConfigurableApplicationContext> reversed = new ArrayList<>(contexts);
        Collections.reverse(reversed);
        reversed.forEach(ConfigurableApplicationContext::close);
    }
}
