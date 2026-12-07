package fr.philo.philosopher.chaos;

/**
 * Pannes injectées dans un philosophe (partie 4 — tests de résilience).
 *
 * @param down     le philosophe répond 503 à tous les messages du protocole (indisponibilité)
 * @param delayMs  délai ajouté avant de traiter chaque message (lenteur)
 * @param failRate proportion de messages refusés en 503, entre 0 et 1 (réseau instable)
 */
public record ChaosSettings(boolean down, long delayMs, double failRate) {

    public static final ChaosSettings NONE = new ChaosSettings(false, 0, 0);

    public ChaosSettings {
        if (delayMs < 0 || failRate < 0 || failRate > 1) {
            throw new IllegalArgumentException("delayMs >= 0 et 0 <= failRate <= 1");
        }
    }
}
