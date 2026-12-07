package fr.philo.philosopher.events;

import fr.philo.common.PhilosopherEvent;

/**
 * Envoi des événements HUNGRY / EATING / DONE au moniteur.
 *
 * <p>C'est une interface : en partie 1 l'envoi se fait en HTTP ({@link HttpEventPublisher}),
 * en partie 6 on ajoutera une implémentation Kafka sans toucher à la boucle du philosophe.
 */
public interface EventPublisher extends AutoCloseable {

    /** Ne doit jamais bloquer longtemps ni lever d'exception : le moniteur est un observateur. */
    void publish(PhilosopherEvent event);

    @Override
    default void close() {
    }
}
