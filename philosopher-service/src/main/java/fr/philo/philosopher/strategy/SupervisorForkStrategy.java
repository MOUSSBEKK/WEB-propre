package fr.philo.philosopher.strategy;

import fr.philo.common.Forks;
import fr.philo.philosopher.config.PhilosopherProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Parties 3.1 et 3.2 — le philosophe demande ses DEUX fourchettes en une seule requête
 * ({@code POST /forks/acquire}). Le superviseur répond "tout ou rien".
 *
 * <p>Le philosophe ne garde jamais une seule fourchette en attendant l'autre : la condition
 * "détention et attente" de Coffman disparaît, donc plus d'interblocage.
 *
 * <p>Que la décision soit correcte sous concurrence dépend du superviseur :
 * {@code supervisor.mode=naive} (3.1, sans verrou) ou {@code supervisor.mode=locked} (3.2).
 */
@Component
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "supervisor")
public class SupervisorForkStrategy implements ForkStrategy {

    private final PhilosopherProperties props;
    private final SupervisorClient supervisor;

    @Autowired
    public SupervisorForkStrategy(PhilosopherProperties props) {
        this(props, new SupervisorClient(props.getSupervisorUrl()));
    }

    SupervisorForkStrategy(PhilosopherProperties props, SupervisorClient supervisor) {
        this.props = props;
        this.supervisor = supervisor;
    }

    @Override
    public String name() {
        return "supervisor";
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        List<Integer> forks = Forks.ringPair(props.getId(), props.getCount());
        while (!supervisor.acquireAll(props.getId(), forks)) {
            Thread.sleep(props.getPollMs()); // refusé (409) : on réessaie plus tard
        }
        return forks;
    }

    @Override
    public void release(List<Integer> forks) {
        supervisor.releaseAll(props.getId(), forks);
    }
}
