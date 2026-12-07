package fr.philo.philosopher.token;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Réception des messages du protocole envoyés par les autres philosophes.
 *
 * <p>Chaque méthode se contente de DÉPOSER le message dans la boîte aux lettres de l'acteur et de
 * répondre 202 Accepted : le traitement se fait ensuite, un message à la fois, dans le thread de
 * l'acteur. Le thread Tomcat ne touche jamais à l'état du protocole.
 */
@RestController
@RequestMapping("/protocol")
@Tag(name = "Protocole par jetons", description = "Messages entre philosophes et observation du protocole (partie 3.3, stratégie token)")
@ConditionalOnProperty(name = "philosopher.strategy", havingValue = "token")
public class ProtocolController {

    private final ProtocolActor actor;
    private final HttpTransport transport;
    private final PeerStates peers;
    private final TokenRejoin rejoin;

    public ProtocolController(ProtocolActor actor, HttpTransport transport, PeerStates peers, TokenRejoin rejoin) {
        this.actor = actor;
        this.transport = transport;
        this.peers = peers;
        this.rejoin = rejoin;
    }

    @Operation(summary = "Recevoir une demande (REQUEST)", description = "Envoyé par un pair qui a faim. Normalement appelé par les autres philosophes, pas à la main.")
    @ApiResponse(responseCode = "202", description = "Déposé dans la boîte aux lettres de l'acteur")
    @ApiResponse(responseCode = "503", description = "Réintégration en cours : l'expéditeur retransmettra")
    @PostMapping("/request")
    public ResponseEntity<Void> request(@RequestBody Request request) {
        return accept(() -> actor.deliver(request));
    }

    @Operation(summary = "Recevoir un jeton (TOKEN)", description = "Attention : un jeton forgé à la main crée une fourchette en double (API non authentifiée).")
    @ApiResponse(responseCode = "202", description = "Déposé dans la boîte aux lettres de l'acteur")
    @ApiResponse(responseCode = "503", description = "Réintégration en cours : l'expéditeur retransmettra")
    @PostMapping("/token")
    public ResponseEntity<Void> token(@RequestBody Token token) {
        return accept(() -> actor.deliver(token));
    }

    @Operation(summary = "Recevoir une fin de repas (RELEASE)")
    @ApiResponse(responseCode = "202", description = "Déposé dans la boîte aux lettres de l'acteur")
    @ApiResponse(responseCode = "503", description = "Réintégration en cours : l'expéditeur retransmettra")
    @PostMapping("/release")
    public ResponseEntity<Void> release(@RequestBody Release release) {
        return accept(() -> actor.deliver(release));
    }

    /**
     * 202 si le message est déposé dans la boîte aux lettres ; 503 tant que la réintégration au démarrage
     * n'est pas terminée (l'expéditeur retransmettra plus tard).
     */
    private ResponseEntity<Void> accept(Runnable delivery) {
        if (!rejoin.isReady()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        delivery.run();
        return ResponseEntity.accepted().build();
    }

    /** État du protocole et des canaux vers les pairs (pour l'analyse des traces). */
    public record ProtocolView(TokenProtocol.State protocol, Map<Integer, String> circuitBreakers,
                               long messagesSent, long failedAttempts) {
    }

    @Operation(summary = "État du protocole", description = "Jetons détenus et versions, file des demandes, compteurs, état des coupe-circuits par pair.")
    @GetMapping("/state")
    public ProtocolView state() {
        return new ProtocolView(actor.state(), transport.circuitStates(), transport.messagesSent(),
                transport.attemptsFailed());
    }

    /**
     * Régénère le jeton d'une fourchette PERDUE (son détenteur est mort en le détenant).
     *
     * <p>C'est une <b>décision d'opérateur</b> : en asynchrone, un programme ne peut pas distinguer un
     * philosophe mort d'un philosophe lent. Garde-fous : refus si un pair détient le jeton, et refus si
     * un pair est injoignable (sauf {@code force=true}, après vérification humaine que le pod est mort).
     * La nouvelle version dépasse toutes les versions connues : l'ancien jeton, s'il réapparaissait,
     * serait rejeté. C'est précisément ce que ZooKeeper automatise avec ses sessions (partie 3.4).
     */
    @Operation(summary = "Régénérer un jeton perdu (opérateur)", description = "Partie 6. Refusé si un pair détient le jeton, ou si un pair est injoignable (sauf force=true).")
    @ApiResponse(responseCode = "200", description = "Jeton recréé avec une version supérieure à toutes les versions connues")
    @ApiResponse(responseCode = "409", description = "Refusé par un garde-fou")
    @PostMapping("/regenerate/{fork}")
    public ResponseEntity<Map<String, Object>> regenerate(@PathVariable int fork,
                                                          @RequestParam(defaultValue = "false") boolean force) {
        Map<Integer, TokenProtocol.State> states = peers.fetch();
        if (states.size() < peers.peerCount() && !force) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "erreur", "Pair(s) injoignable(s) : impossible de garantir que le jeton est perdu",
                    "joignables", states.keySet()));
        }
        for (var entry : states.entrySet()) {
            if (entry.getValue().heldTokens().containsKey(fork)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                        "erreur", "Le jeton de F" + fork + " est détenu par P" + entry.getKey()));
            }
        }
        long maxKnown = actor.state().knownVersions().getOrDefault(fork, 0L);
        for (TokenProtocol.State s : states.values()) {
            maxKnown = Math.max(maxKnown, s.knownVersions().getOrDefault(fork, 0L));
        }
        long version = actor.regenerate(fork, maxKnown + 1).join();
        return ResponseEntity.ok(Map.of("fork", fork, "version", version));
    }
}
