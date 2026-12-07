package fr.philo.monitor.metrics;

import fr.philo.monitor.service.MonitorModels.AnomalyType;
import fr.philo.monitor.service.MonitorModels.PhilosopherStatus;
import fr.philo.monitor.service.MonitorService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Partie 6 — les indicateurs du moniteur exposés à Prometheus ({@code /actuator/prometheus}) :
 * équité (Jain), repas, anomalies par type, philosophes bloqués, interblocage suspecté.
 * Grafana les affiche ; une alerte peut être déclenchée sur {@code monitor_anomalies > 0}.
 */
@Component
public class MonitorMetrics {

    public MonitorMetrics(MonitorService monitor, MeterRegistry registry) {
        Gauge.builder("monitor.jain.index", monitor, m -> m.snapshot().jainIndex())
                .description("Indice d'équité de Jain sur les repas").register(registry);
        Gauge.builder("monitor.meals", monitor, m -> m.snapshot().totalMeals())
                .description("Repas observés").register(registry);
        Gauge.builder("monitor.philosophers.blocked", monitor,
                        m -> m.snapshot().philosophers().stream().filter(PhilosopherStatus::blocked).count())
                .description("Philosophes affamés depuis plus du seuil").register(registry);
        Gauge.builder("monitor.deadlock.suspected", monitor, m -> m.snapshot().suspectedDeadlock() ? 1 : 0)
                .description("1 si un interblocage est suspecté").register(registry);
        for (AnomalyType type : AnomalyType.values()) {
            Gauge.builder("monitor.anomalies", monitor, m -> m.snapshot().anomalyCounts().getOrDefault(type, 0L))
                    .tag("type", type.name()).description("Anomalies détectées").register(registry);
        }
    }
}
