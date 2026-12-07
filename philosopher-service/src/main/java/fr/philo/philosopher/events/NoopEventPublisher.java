package fr.philo.philosopher.events;

import fr.philo.common.PhilosopherEvent;

/** Implémentation qui n'envoie rien : utilisée quand aucun moniteur n'est configuré. */
public class NoopEventPublisher implements EventPublisher {

    @Override
    public void publish(PhilosopherEvent event) {
        // volontairement vide
    }
}
