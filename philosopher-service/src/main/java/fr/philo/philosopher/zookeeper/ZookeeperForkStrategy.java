package fr.philo.philosopher.zookeeper;

import fr.philo.common.Forks;
import fr.philo.philosopher.strategy.ForkStrategy;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.recipes.locks.InterProcessLock;
import org.apache.curator.framework.recipes.locks.InterProcessMultiLock;
import org.apache.curator.framework.recipes.locks.InterProcessMutex;
import org.apache.curator.framework.state.ConnectionState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Partie 3.4 — exclusion mutuelle par <b>verrous distribués ZooKeeper</b> (recettes Apache Curator).
 *
 * <h2>Principe</h2>
 * Chaque fourchette k est un verrou ZooKeeper situé à {@code /philo/forks/fork-k}. Pour le prendre,
 * Curator crée un znode <b>éphémère séquentiel</b> sous ce chemin :
 * <ul>
 *   <li>si c'est le plus petit numéro, on a le verrou ;</li>
 *   <li>sinon on pose une <i>watch</i> sur le znode qui nous précède immédiatement, et on attend qu'il
 *       disparaisse (pas d'effet de troupeau). Résultat : une file d'attente FIFO par fourchette.</li>
 * </ul>
 * Éphémère = lié à la SESSION du philosophe : s'il meurt, ZooKeeper supprime ses znodes à
 * l'expiration de la session, et ses fourchettes sont libérées automatiquement.
 *
 * <h2>Pas d'interblocage</h2>
 * Les deux verrous sont toujours pris dans l'ORDRE CROISSANT des numéros de fourchette
 * (règle de Havender) : l'attente circulaire est impossible. {@link InterProcessMultiLock} prend les
 * verrous dans l'ordre de la liste et relâche ceux déjà obtenus en cas d'échec.
 *
 * <h2>Piège à connaître</h2>
 * Si la session expire (longue pause GC, coupure réseau), ZooKeeper libère les fourchettes alors que
 * le processus peut encore croire les détenir. On écoute donc l'état de la connexion
 * ({@link #isLockPossiblyLost()}). La parade complète s'appelle un <i>fencing token</i>.
 */
public class ZookeeperForkStrategy implements ForkStrategy {

    private static final Logger log = LoggerFactory.getLogger(ZookeeperForkStrategy.class);
    public static final String ROOT = "/philo/forks/fork-";

    private final CuratorFramework client;
    private final int id;
    private final int count;
    private final Map<Integer, InterProcessMutex> mutexes = new ConcurrentHashMap<>();
    private volatile InterProcessLock current;
    private volatile boolean lockPossiblyLost;

    public ZookeeperForkStrategy(CuratorFramework client, int id, int count) {
        this.client = client;
        this.id = id;
        this.count = count;
        client.getConnectionStateListenable().addListener((c, state) -> onConnectionStateChanged(state));
    }

    @Override
    public String name() {
        return "zookeeper";
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        return acquire(Forks.ringPair(id, count));
    }

    /** Prend les verrous des fourchettes données, toujours dans l'ordre croissant. */
    public List<Integer> acquire(List<Integer> forks) throws InterruptedException {
        List<Integer> sorted = forks.stream().sorted().toList();
        List<InterProcessLock> locks = new ArrayList<>();
        for (int fork : sorted) {
            locks.add(mutexes.computeIfAbsent(fork, f -> new InterProcessMutex(client, ROOT + f)));
        }
        InterProcessMultiLock both = new InterProcessMultiLock(locks);
        try {
            both.acquire();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Impossible de prendre les verrous ZooKeeper " + sorted, e);
        }
        lockPossiblyLost = false;
        current = both;
        return sorted;
    }

    @Override
    public void release(List<Integer> forks) {
        InterProcessLock lock = current;
        current = null;
        if (lock == null) {
            return;
        }
        try {
            lock.release();
        } catch (Exception e) {
            // Session déjà expirée : ZooKeeper a déjà supprimé nos znodes éphémères.
            log.warn("Libération des verrous {} impossible : {}", forks, e.getMessage());
        }
    }

    private void onConnectionStateChanged(ConnectionState state) {
        if (state == ConnectionState.SUSPENDED || state == ConnectionState.LOST) {
            if (current != null) {
                lockPossiblyLost = true;
                log.error("Philosophe {} : connexion ZooKeeper {} alors qu'il détient des fourchettes", id, state);
            }
        }
    }

    /** Vrai si la connexion a été perdue pendant qu'on détenait les verrous. */
    public boolean isLockPossiblyLost() {
        return lockPossiblyLost;
    }

    /** Vrai si ce processus croit détenir le verrou de cette fourchette. */
    public boolean believesItHolds(int fork) {
        InterProcessMutex mutex = mutexes.get(fork);
        return mutex != null && mutex.isAcquiredInThisProcess();
    }
}
