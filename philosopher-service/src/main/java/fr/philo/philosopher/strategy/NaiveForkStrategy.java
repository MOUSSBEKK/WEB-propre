package fr.philo.philosopher.strategy;

import fr.philo.common.Forks;
import fr.philo.philosopher.config.PhilosopherProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Partie 2 — stratégie NAÏVE, telle que décrite par le sujet :
 * <ol>
 *   <li>le philosophe demande au superviseur si sa fourchette GAUCHE est disponible ;</li>
 *   <li>si oui, il la demande ; sinon il réessaie un peu plus tard ;</li>
 *   <li>une fois la gauche obtenue, il fait de même pour la DROITE, en gardant la gauche.</li>
 * </ol>
 *
 * <p>Défauts volontaires (recensés par les tests) :
 * <ul>
 *   <li>"est-elle libre ?" puis "je la prends" : deux requêtes séparées, la réponse peut être
 *       périmée entre les deux (TOCTOU) ;</li>
 *   <li>il garde la gauche en attendant la droite (<i>hold and wait</i>) : si tous prennent leur
 *       gauche en même temps, personne n'obtient sa droite — <b>interblocage</b> ;</li>
 *   <li>l'attente est active (interrogations répétées), sans file d'attente : <b>famine</b> possible.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "naive")
public class NaiveForkStrategy implements ForkStrategy {

    private final PhilosopherProperties props;
    private final SupervisorClient supervisor;

    /** Constructeur utilisé par Spring (deux constructeurs : il faut lui indiquer lequel). */
    @Autowired
    public NaiveForkStrategy(PhilosopherProperties props) {
        this(props, new SupervisorClient(props.getSupervisorUrl()));
    }

    /** Constructeur des tests unitaires : on y injecte un faux client (mock Mockito). */
    NaiveForkStrategy(PhilosopherProperties props, SupervisorClient supervisor) {
        this.props = props;
        this.supervisor = supervisor;
    }

    @Override
    public String name() {
        return "naive";
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        int left = Forks.left(props.getId(), props.getCount());
        int right = Forks.right(props.getId(), props.getCount());
        takeOne(left);
        Thread.sleep(props.getPauseBetweenForksMs());
        takeOne(right);
        return List.of(left, right);
    }

    private void takeOne(int fork) throws InterruptedException {
        while (true) {
            if (supervisor.isAvailable(fork) && supervisor.take(fork, props.getId())) {
                return;
            }
            Thread.sleep(props.getPollMs());
        }
    }

    @Override
    public void release(List<Integer> forks) {
        for (int fork : forks) {
            supervisor.release(fork, props.getId());
        }
    }
}
