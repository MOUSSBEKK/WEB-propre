package fr.philo.philosopher.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuration d'un philosophe, lue dans {@code philosopher.yml}, dans les variables
 * d'environnement (ex. {@code PHILOSOPHER_ID=3}) ou en ligne de commande ({@code --philosopher.id=3}).
 *
 * <p>Toutes les durées sont en millisecondes.
 */
@ConfigurationProperties(prefix = "philosopher")
public class PhilosopherProperties {

    /** Identifiant du philosophe, de 0 à count - 1. */
    private int id = 0;

    /** Nombre total de philosophes autour de la table (= nombre de fourchettes). */
    private int count = 5;

    /** Façon d'obtenir les fourchettes : spoiled (partie 1), puis naive, supervisor, token, zookeeper. */
    private String strategy = "spoiled";

    private long thinkMinMs = 500;
    private long thinkMaxMs = 1500;
    private long eatMinMs = 500;
    private long eatMaxMs = 1500;

    /** Nombre de repas avant de s'arrêter ; 0 = boucle infinie (comme dans le sujet). */
    private int meals = 0;

    /** Démarrer la boucle automatiquement au lancement du service. */
    private boolean autoStart = true;

    /** URL du moniteur (ex. http://localhost:8080). Vide = aucun événement envoyé. */
    private String monitorUrl;

    /** Graine du générateur aléatoire : fixée, elle rend une exécution reproductible. */
    private Long seed;

    /** URL du superviseur (parties 2, 3.1, 3.2), ex. http://localhost:8090. */
    private String supervisorUrl = "http://localhost:8090";

    /** Intervalle entre deux interrogations du superviseur quand une fourchette est prise. */
    private long pollMs = 50;

    /**
     * Partie 2 : pause entre la prise de la 1re fourchette et la demande de la 2e. Plus elle est longue,
     * plus l'interblocage (chacun tient sa fourchette gauche) devient probable : utile en démonstration.
     */
    private long pauseBetweenForksMs = 0;

    /**
     * Partie 3.3 : URL de chaque philosophe, dans l'ordre des identifiants (y compris soi-même,
     * qui est ignoré). Ex. {@code http://localhost:8081,http://localhost:8082,...}
     */
    private List<String> peers = new ArrayList<>();

    /**
     * Alternative à {@code peers} (pratique sous Kubernetes) : modèle d'URL où {@code %d} est
     * remplacé par l'identifiant, ex. {@code http://philosopher-%d.philosopher:8080}.
     */
    private String peerUrlTemplate;

    /** Réglages propres au protocole par jetons. */
    private final Token token = new Token();

    /** Réglages propres à la stratégie ZooKeeper (partie 3.4). */
    private final Zookeeper zookeeper = new Zookeeper();

    public static class Zookeeper {
        /** Adresse(s) de l'ensemble ZooKeeper, ex. localhost:2181 ou zk1:2181,zk2:2181,zk3:2181. */
        private String connect = "localhost:2181";
        /** Au-delà de ce délai sans nouvelles, ZooKeeper considère la session (le philosophe) morte. */
        private int sessionTimeoutMs = 5000;

        public String getConnect() { return connect; }
        public void setConnect(String connect) { this.connect = connect; }
        public int getSessionTimeoutMs() { return sessionTimeoutMs; }
        public void setSessionTimeoutMs(int sessionTimeoutMs) { this.sessionTimeoutMs = sessionTimeoutMs; }
    }

    public Zookeeper getZookeeper() { return zookeeper; }

    /** Transport des événements vers le moniteur (partie 6). */
    private final Events events = new Events();

    public static class Events {
        /** http (partie 1), kafka (partie 6) ou none. */
        private String transport = "http";
        /** Topic Kafka des événements. */
        private String topic = "philosopher-events";

        public String getTransport() { return transport; }
        public void setTransport(String transport) { this.transport = transport; }
        public String getTopic() { return topic; }
        public void setTopic(String topic) { this.topic = topic; }
    }

    public Events getEvents() { return events; }

    /** Réglages du calcul Master–Worker (partie 5). */
    private final GraphSettings graph = new GraphSettings();

    public static class GraphSettings {
        /** Au-delà de ce délai, une tâche est réattribuée à un autre Worker (ms). */
        private long taskTimeoutMs = 10_000;
        /** Nombre maximal de tentatives par tâche. */
        private int maxAttempts = 5;

        public long getTaskTimeoutMs() { return taskTimeoutMs; }
        public void setTaskTimeoutMs(long taskTimeoutMs) { this.taskTimeoutMs = taskTimeoutMs; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    }

    public GraphSettings getGraph() { return graph; }

    public static class Token {
        /** Règle d'attribution des fourchettes : ring (Fi, Fi+1) ou random (deux au hasard). */
        private String forkRule = "ring";
        /** Délai maximal entre deux retransmissions d'un message vers un pair (ms). */
        private long maxBackoffMs = 2000;
        /** Au démarrage, attente maximale de TOUS les pairs avant de se réintégrer (ms). */
        private long rejoinTimeoutMs = 30_000;

        public long getRejoinTimeoutMs() { return rejoinTimeoutMs; }
        public void setRejoinTimeoutMs(long rejoinTimeoutMs) { this.rejoinTimeoutMs = rejoinTimeoutMs; }

        public String getForkRule() { return forkRule; }
        public void setForkRule(String forkRule) { this.forkRule = forkRule; }
        public long getMaxBackoffMs() { return maxBackoffMs; }
        public void setMaxBackoffMs(long maxBackoffMs) { this.maxBackoffMs = maxBackoffMs; }
    }

    /** Liste des URL des N philosophes, calculée depuis {@code peers} ou {@code peerUrlTemplate}. */
    public List<String> resolvePeerUrls() {
        if (!peers.isEmpty()) {
            if (peers.size() != count) {
                throw new IllegalStateException("philosopher.peers doit contenir " + count + " URL");
            }
            return List.copyOf(peers);
        }
        if (peerUrlTemplate == null || peerUrlTemplate.isBlank()) {
            throw new IllegalStateException("Configurer philosopher.peers ou philosopher.peer-url-template");
        }
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            urls.add(String.format(peerUrlTemplate, i));
        }
        return urls;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }
    public String getStrategy() { return strategy; }
    public void setStrategy(String strategy) { this.strategy = strategy; }
    public long getThinkMinMs() { return thinkMinMs; }
    public void setThinkMinMs(long thinkMinMs) { this.thinkMinMs = thinkMinMs; }
    public long getThinkMaxMs() { return thinkMaxMs; }
    public void setThinkMaxMs(long thinkMaxMs) { this.thinkMaxMs = thinkMaxMs; }
    public long getEatMinMs() { return eatMinMs; }
    public void setEatMinMs(long eatMinMs) { this.eatMinMs = eatMinMs; }
    public long getEatMaxMs() { return eatMaxMs; }
    public void setEatMaxMs(long eatMaxMs) { this.eatMaxMs = eatMaxMs; }
    public int getMeals() { return meals; }
    public void setMeals(int meals) { this.meals = meals; }
    public boolean isAutoStart() { return autoStart; }
    public void setAutoStart(boolean autoStart) { this.autoStart = autoStart; }
    public String getMonitorUrl() { return monitorUrl; }
    public void setMonitorUrl(String monitorUrl) { this.monitorUrl = monitorUrl; }
    public Long getSeed() { return seed; }
    public void setSeed(Long seed) { this.seed = seed; }
    public String getSupervisorUrl() { return supervisorUrl; }
    public void setSupervisorUrl(String supervisorUrl) { this.supervisorUrl = supervisorUrl; }
    public long getPollMs() { return pollMs; }
    public void setPollMs(long pollMs) { this.pollMs = pollMs; }
    public long getPauseBetweenForksMs() { return pauseBetweenForksMs; }
    public void setPauseBetweenForksMs(long pauseBetweenForksMs) { this.pauseBetweenForksMs = pauseBetweenForksMs; }
    public List<String> getPeers() { return peers; }
    public void setPeers(List<String> peers) { this.peers = peers; }
    public String getPeerUrlTemplate() { return peerUrlTemplate; }
    public void setPeerUrlTemplate(String peerUrlTemplate) { this.peerUrlTemplate = peerUrlTemplate; }
    public Token getToken() { return token; }
}
