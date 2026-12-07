package fr.philo.philosopher.strategy;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Partie 1 — philosophes "gâtés" : aucune ressource partagée, donc rien à demander.
 * Tous les philosophes peuvent manger en même temps.
 *
 * <p>{@code @ConditionalOnProperty} : ce bean n'existe que si {@code philosopher.strategy=spoiled}
 * (c'est aussi la valeur par défaut, grâce à {@code matchIfMissing}).
 */
@Component
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "spoiled", matchIfMissing = true)
public class SpoiledForkStrategy implements ForkStrategy {

    @Override
    public String name() {
        return "spoiled";
    }

    @Override
    public List<Integer> acquire() {
        return List.of();
    }

    @Override
    public void release(List<Integer> forks) {
        // rien à rendre
    }
}
