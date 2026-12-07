package fr.philo.philosopher.token;

import fr.philo.philosopher.config.PhilosopherProperties;
import fr.philo.philosopher.strategy.ForkStrategy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * Partie 3.3 — stratégie "jetons" : AUCUN superviseur, les philosophes s'arrangent entre eux
 * avec le protocole {@link TokenProtocol}.
 */
@Component
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "token")
public class TokenForkStrategy implements ForkStrategy {

    private final PhilosopherProperties props;
    private final ProtocolActor actor;
    private final ForkAssignmentRule rule;
    private final TokenRejoin rejoin;

    public TokenForkStrategy(PhilosopherProperties props, ProtocolActor actor, ForkAssignmentRule rule,
                             TokenRejoin rejoin) {
        this.props = props;
        this.actor = actor;
        this.rule = rule;
        this.rejoin = rejoin;
    }

    @Override
    public String name() {
        return "token";
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        List<Integer> forks = rule.forksFor(props.getId());
        try {
            rejoin.ready().get();      // jamais de demande avant la réintégration au démarrage
        } catch (ExecutionException e) {
            throw new IllegalStateException("Réintégration impossible", e.getCause());
        }
        try {
            actor.hungry(forks).get(); // attend que le protocole dise "tu peux manger"
        } catch (InterruptedException e) {
            // Arrêté pendant l'attente : on RETIRE la demande, sinon elle resterait active et,
            // une fois servie, le philosophe garderait ses jetons pour toujours.
            actor.cancel();
            throw e;
        } catch (ExecutionException e) {
            throw new IllegalStateException("Protocole par jetons en erreur", e.getCause());
        }
        return forks;
    }

    @Override
    public void release(List<Integer> forks) {
        actor.done();
    }
}
