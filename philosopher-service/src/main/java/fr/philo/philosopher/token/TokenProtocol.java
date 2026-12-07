package fr.philo.philosopher.token;

import fr.philo.common.LamportClock;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Partie 3.3 — le protocole distribué d'exclusion mutuelle par jetons, côté d'UN philosophe.
 *
 * <h2>Idée</h2>
 * Chaque fourchette a un jeton unique ; le posséder donne le droit exclusif de s'en servir.
 * Au départ, Pi possède le jeton de Fi. Les jetons circulent ensuite entre philosophes.
 * Il n'y a AUCUN coordinateur : chaque philosophe applique les mêmes règles avec ce qu'il sait.
 *
 * <h2>Règles</h2>
 * <ol>
 *   <li><b>Faim</b> : on crée une demande (from, seq, ts = horloge de Lamport, fourchettes voulues),
 *       on la mémorise et on la DIFFUSE à tous.</li>
 *   <li><b>Réception</b> d'un message : horloge = max(locale, reçue) + 1 ; une demande est mémorisée
 *       dans la file {@code pending}, triée par priorité (ts, from).</li>
 *   <li><b>Cession</b> (réévaluée après chaque événement) : pour chaque jeton détenu, si je ne mange
 *       pas, je regarde la demande la plus ancienne qui veut cette fourchette. Si ce n'est pas la
 *       mienne, je lui envoie le jeton — même si j'ai faim (préemption par ancienneté).</li>
 *   <li><b>Repas</b> : je mange dès que je détiens les jetons de TOUTES mes fourchettes.</li>
 *   <li><b>Fin du repas</b> : je retire ma demande, je diffuse RELEASE, puis j'applique la règle 3.</li>
 * </ol>
 *
 * <h2>Propriétés (à savoir redémontrer)</h2>
 * <ul>
 *   <li><b>Exclusion mutuelle</b> : un seul jeton par fourchette ; on l'envoie puis on l'oublie ;
 *       un doublon (retransmission) est rejeté grâce à sa version. Deux philosophes ne peuvent donc
 *       jamais détenir le même jeton, et il faut le jeton pour manger.</li>
 *   <li><b>Pas d'interblocage</b> : la demande la plus ancienne R n'attend que des jetons libres
 *       (envoyés vers R), détenus par un mangeur (rendus en temps fini) ou détenus par un affamé plus
 *       jeune (qui doit les céder, règle 3). R finit donc par manger : il n'y a pas de cycle d'attente.</li>
 *   <li><b>Pas de famine</b> : quand tout le monde connaît R, toute nouvelle demande a un horodatage
 *       plus grand (propriété de Lamport). Les demandes plus anciennes que R sont en nombre fini et
 *       décroissant : R devient la plus ancienne, puis mange.</li>
 * </ul>
 *
 * <p><b>Concurrence</b> : cette classe n'est PAS thread-safe, volontairement. Elle est toujours appelée
 * depuis un seul thread ({@link ProtocolActor}) : aucun verrou à raisonner, comportement déterministe.
 */
public final class TokenProtocol {

    private final int self;
    private final int count;
    private final LamportClock clock;
    private final Transport transport;

    /** Jetons détenus : fourchette → version courante du jeton. */
    private final Map<Integer, Long> held = new TreeMap<>();
    /** Plus grande version vue pour chaque fourchette : sert à rejeter les doublons. */
    private final Map<Integer, Long> knownVersion = new HashMap<>();
    /** Demandes connues et non terminées, de la plus ancienne à la plus récente. */
    private final TreeSet<Request> pending = new TreeSet<>(TokenMessages.PRIORITY);
    /** Pour chaque philosophe, le numéro de sa dernière demande terminée (pour ignorer les retards). */
    private final long[] lastReleasedSeq;

    private long nextSeq = 1;
    private Request myRequest;
    private boolean eating;
    private Runnable onEat;

    private final Stats stats = new Stats();

    /** Compteurs, utiles pour l'analyse des traces et la comparaison avec ZooKeeper. */
    public static final class Stats {
        public long requestsBroadcast;
        public long releasesBroadcast;
        public long tokensSent;
        public long tokensReceived;
        public long preemptions;
        public long duplicatesIgnored;
        public long meals;
    }

    public TokenProtocol(int self, int count, LamportClock clock, Transport transport) {
        if (self < 0 || self >= count) {
            throw new IllegalArgumentException("Philosophe " + self + " hors de [0, " + count + "[");
        }
        this.self = self;
        this.count = count;
        this.clock = clock;
        this.transport = transport;
        this.lastReleasedSeq = new long[count];
        // État initial : Pi détient le jeton de la fourchette Fi (version 0).
        held.put(self, 0L);
        for (int fork = 0; fork < count; fork++) {
            knownVersion.put(fork, 0L);
        }
    }

    // ------------------------------------------------------------------ redémarrage (partie 6)

    /**
     * <b>Réintégration après un redémarrage</b> (Docker ou Kubernetes relancent un philosophe tombé).
     * Un philosophe qui redémarre a perdu sa mémoire ; avant de manger, il se resynchronise à partir de
     * l'état de ses pairs, sinon :
     * <ul>
     *   <li>il recréerait son jeton initial alors que celui-ci circule ailleurs : DEUX jetons ;</li>
     *   <li>il repartirait à la demande n° 1, que ses pairs ignoreraient comme déjà terminée ;</li>
     *   <li>la demande de sa "vie précédente" resterait chez ses pairs, éternellement prioritaire.</li>
     * </ul>
     * Règle de sûreté : on ne garde le jeton initial que si AUCUN pair ne l'a jamais vu circuler.
     *
     * @param peers états des pairs joignables (les injoignables sont simplement absents)
     */
    public void rejoin(List<State> peers) {
        boolean tokenCirculated = false;
        long previousLifeSeq = 0;
        for (State peer : peers) {
            clock.onReceive(peer.lamport());
            for (int j = 0; j < count && j < peer.lastReleasedSeq().size(); j++) {
                lastReleasedSeq[j] = Math.max(lastReleasedSeq[j], peer.lastReleasedSeq().get(j));
            }
            peer.knownVersions().forEach((fork, version) -> knownVersion.merge(fork, version, Math::max));
            if (peer.heldTokens().containsKey(self) || peer.knownVersions().getOrDefault(self, 0L) > 0) {
                tokenCirculated = true;
            }
            for (Request r : peer.pending()) {
                if (r.from() == self) {
                    previousLifeSeq = Math.max(previousLifeSeq, r.seq());
                }
            }
        }
        if (tokenCirculated) {
            held.remove(self); // le jeton est ailleurs (ou perdu) : surtout ne pas le dupliquer
        }
        // Reprendre la numérotation des demandes après tout ce que les pairs connaissent de moi.
        long lastKnown = Math.max(lastReleasedSeq[self], previousLifeSeq);
        nextSeq = Math.max(nextSeq, lastKnown + 1);
        if (previousLifeSeq > lastReleasedSeq[self]) {
            // Annuler la demande de ma vie précédente, encore mémorisée par les pairs.
            lastReleasedSeq[self] = previousLifeSeq;
            stats.releasesBroadcast++;
            transport.broadcastRelease(new Release(self, previousLifeSeq, clock.tick()));
        }
        // Récupérer les demandes en cours des autres philosophes.
        for (State peer : peers) {
            Request active = peer.myRequest();
            if (active != null && active.from() != self && active.seq() > lastReleasedSeq[active.from()]) {
                pending.removeIf(p -> p.from() == active.from() && p.seq() < active.seq());
                pending.add(active);
            }
        }
        reevaluate();
    }

    /**
     * Régénération d'un jeton PERDU (décision d'opérateur, voir {@code POST /protocol/regenerate}).
     * La version doit être strictement supérieure à toutes celles déjà vues : ainsi, si l'ancien
     * jeton réapparaissait (retransmission tardive), il serait rejeté comme doublon.
     */
    public void adoptToken(int fork, long version) {
        if (held.containsKey(fork)) {
            return;
        }
        knownVersion.merge(fork, version, Math::max);
        held.put(fork, knownVersion.get(fork));
        reevaluate();
    }

    // ------------------------------------------------------------------ événements locaux

    /**
     * Règle 1 — le philosophe a faim et veut ces fourchettes.
     *
     * @param onEat appelé (une fois) quand le philosophe peut manger
     */
    public void hungry(List<Integer> forks, Runnable onEat) {
        if (myRequest != null || eating) {
            throw new IllegalStateException("Le philosophe " + self + " a déjà une demande en cours");
        }
        for (int fork : forks) {
            if (fork < 0 || fork >= count) {
                throw new IllegalArgumentException("Fourchette " + fork + " inexistante");
            }
        }
        myRequest = new Request(self, nextSeq++, clock.tick(), forks);
        this.onEat = onEat;
        pending.add(myRequest);
        stats.requestsBroadcast++;
        transport.broadcastRequest(myRequest);
        reevaluate();
    }

    /** Règle 5 — fin du repas. */
    public void done() {
        if (!eating) {
            throw new IllegalStateException("Le philosophe " + self + " ne mange pas");
        }
        eating = false;
        stats.meals++;
        pending.remove(myRequest);
        lastReleasedSeq[self] = myRequest.seq();
        stats.releasesBroadcast++;
        transport.broadcastRelease(new Release(self, myRequest.seq(), clock.tick()));
        myRequest = null;
        reevaluate();
    }

    // ------------------------------------------------------------------ messages reçus

    /** Règle 2 — une demande arrive. */
    public void onRequest(Request request) {
        clock.onReceive(request.ts());
        if (request.from() == self || request.from() < 0 || request.from() >= count) {
            return;
        }
        if (request.seq() <= lastReleasedSeq[request.from()] || pending.contains(request)) {
            stats.duplicatesIgnored++; // retransmission ou demande déjà terminée
            return;
        }
        // Une demande plus récente du même philosophe rend les précédentes obsolètes
        // (utile si leur RELEASE s'est perdu ou n'est pas encore arrivé).
        pending.removeIf(p -> p.from() == request.from() && p.seq() < request.seq());
        lastReleasedSeq[request.from()] = Math.max(lastReleasedSeq[request.from()], request.seq() - 1);
        pending.add(request);
        reevaluate();
    }

    /** Un jeton arrive. */
    public void onToken(Token token) {
        clock.onReceive(token.ts());
        // Même un doublon apporte une information utile : les demandes que l'expéditeur sait terminées.
        mergeReleased(token.released());
        long known = knownVersion.getOrDefault(token.fork(), 0L);
        if (token.version() <= known) {
            stats.duplicatesIgnored++; // doublon : ce jeton a déjà été reçu (et peut-être déjà renvoyé)
            reevaluate();
            return;
        }
        knownVersion.put(token.fork(), token.version());
        held.put(token.fork(), token.version());
        stats.tokensReceived++;
        reevaluate();
    }

    /**
     * Fusionne la connaissance des demandes terminées transportée par un jeton, puis oublie les demandes
     * périmées. Sûr : un pair ne sait une demande terminée que si elle l'est vraiment, donc une demande
     * active n'est jamais oubliée.
     */
    private void mergeReleased(List<Long> released) {
        boolean changed = false;
        for (int j = 0; j < count && j < released.size(); j++) {
            if (released.get(j) > lastReleasedSeq[j]) {
                lastReleasedSeq[j] = released.get(j);
                changed = true;
            }
        }
        if (changed) {
            pending.removeIf(p -> p.seq() <= lastReleasedSeq[p.from()]);
        }
    }

    /**
     * Le philosophe renonce à sa demande (arrêt pendant qu'il attend, ou pendant qu'il mange).
     * Sans cela, une demande abandonnée resterait active : une fois servie, le philosophe "mangerait"
     * pour toujours et ne rendrait jamais ses jetons (bug trouvé par la relecture indépendante).
     */
    public void cancel() {
        if (eating) {
            done();
            return;
        }
        if (myRequest == null) {
            return;
        }
        pending.remove(myRequest);
        lastReleasedSeq[self] = myRequest.seq();
        stats.releasesBroadcast++;
        transport.broadcastRelease(new Release(self, myRequest.seq(), clock.tick()));
        myRequest = null;
        onEat = null;
        reevaluate();
    }

    /** Un philosophe a fini de manger : on oublie sa demande. */
    public void onRelease(Release release) {
        clock.onReceive(release.ts());
        if (release.from() < 0 || release.from() >= count) {
            return;
        }
        lastReleasedSeq[release.from()] = Math.max(lastReleasedSeq[release.from()], release.seq());
        pending.removeIf(p -> p.from() == release.from() && p.seq() <= release.seq());
        reevaluate();
    }

    // ------------------------------------------------------------------ cœur du protocole

    /** Règles 3 et 4, appliquées après CHAQUE événement. */
    private void reevaluate() {
        if (eating) {
            return; // un philosophe qui mange garde ses jetons jusqu'à la fin du repas
        }
        // Règle 3 : céder chaque jeton à la plus ancienne demande qui le veut, si ce n'est pas la mienne.
        for (Integer fork : new ArrayList<>(held.keySet())) {
            Request oldest = oldestWanting(fork);
            if (oldest != null && oldest.from() != self) {
                if (myRequest != null && myRequest.forks().contains(fork)) {
                    stats.preemptions++; // j'ai faim aussi, mais je suis plus jeune : je cède
                }
                sendToken(fork, oldest.from());
            }
        }
        // Règle 4 : manger si l'on détient toutes ses fourchettes.
        if (myRequest != null && held.keySet().containsAll(myRequest.forks())) {
            eating = true;
            Runnable callback = onEat;
            onEat = null;
            if (callback != null) {
                callback.run();
            }
        }
    }

    private Request oldestWanting(int fork) {
        for (Request request : pending) {
            if (request.forks().contains(fork)) {
                return request;
            }
        }
        return null;
    }

    private void sendToken(int fork, int to) {
        long version = held.remove(fork) + 1;
        knownVersion.put(fork, version);
        stats.tokensSent++;
        transport.sendToken(to, new Token(fork, version, self, clock.tick(),
                Arrays.stream(lastReleasedSeq).boxed().toList()));
    }

    // ------------------------------------------------------------------ observation

    /** Photographie de l'état (pour {@code GET /protocol/state} et les tests). */
    public record State(int id, boolean eating, Request myRequest, Map<Integer, Long> heldTokens,
                        List<Request> pending, long lamport, long requestsBroadcast, long releasesBroadcast,
                        long tokensSent, long tokensReceived, long preemptions, long duplicatesIgnored,
                        long meals, List<Long> lastReleasedSeq, Map<Integer, Long> knownVersions) {
    }

    public State state() {
        return new State(self, eating, myRequest, Map.copyOf(held), List.copyOf(pending), clock.current(),
                stats.requestsBroadcast, stats.releasesBroadcast, stats.tokensSent, stats.tokensReceived,
                stats.preemptions, stats.duplicatesIgnored, stats.meals,
                Arrays.stream(lastReleasedSeq).boxed().toList(), Map.copyOf(knownVersion));
    }

    /** Plus grande version connue du jeton d'une fourchette. */
    public long knownVersion(int fork) {
        return knownVersion.getOrDefault(fork, 0L);
    }

    public boolean isEating() {
        return eating;
    }

    public boolean holds(int fork) {
        return held.containsKey(fork);
    }
}
