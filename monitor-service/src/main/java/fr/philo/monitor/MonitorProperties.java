package fr.philo.monitor;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Réglages du moniteur ({@code monitor.yml}). */
@ConfigurationProperties(prefix = "monitor")
public class MonitorProperties {

    /** Au-delà de cette attente (ms), un philosophe affamé est signalé "bloqué". */
    private long longWaitMs = 5000;

    /** Nombre maximal d'événements conservés par philosophe. */
    private int historySize = 2000;

    /** Nombre d'événements récents affichés sur le tableau de bord. */
    private int recentEvents = 30;

    public long getLongWaitMs() { return longWaitMs; }
    public void setLongWaitMs(long longWaitMs) { this.longWaitMs = longWaitMs; }
    public int getHistorySize() { return historySize; }
    public void setHistorySize(int historySize) { this.historySize = historySize; }
    public int getRecentEvents() { return recentEvents; }
    public void setRecentEvents(int recentEvents) { this.recentEvents = recentEvents; }
}
