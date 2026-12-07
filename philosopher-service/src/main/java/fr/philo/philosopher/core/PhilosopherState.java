package fr.philo.philosopher.core;

/** État courant d'un philosophe, exposé par {@code GET /api/status}. */
public enum PhilosopherState {
    STOPPED,
    THINKING,
    HUNGRY,
    EATING
}
