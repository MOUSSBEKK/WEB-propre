package fr.philo.philosopher.token;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lecture de l'état du protocole chez les pairs ({@code GET /protocol/state}), pour la réintégration
 * après redémarrage et pour la régénération d'un jeton perdu. Un pair injoignable est simplement absent
 * du résultat.
 */
public class PeerStates {

    private static final Logger log = LoggerFactory.getLogger(PeerStates.class);

    private final int self;
    private final List<String> peerUrls;
    private final ObjectMapper mapper;
    private final RestClient client;

    public PeerStates(int self, List<String> peerUrls, ObjectMapper mapper) {
        this.self = self;
        this.peerUrls = peerUrls;
        this.mapper = mapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(500));
        factory.setReadTimeout(Duration.ofSeconds(1));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    /** État des pairs joignables : identifiant → état. */
    public Map<Integer, TokenProtocol.State> fetch() {
        Map<Integer, TokenProtocol.State> states = new LinkedHashMap<>();
        for (int id = 0; id < peerUrls.size(); id++) {
            if (id == self) {
                continue;
            }
            try {
                JsonNode view = client.get().uri(peerUrls.get(id) + "/protocol/state").retrieve().body(JsonNode.class);
                states.put(id, mapper.treeToValue(view.get("protocol"), TokenProtocol.State.class));
            } catch (Exception e) {
                log.debug("Pair {} injoignable : {}", id, e.getMessage());
            }
        }
        return states;
    }

    public int peerCount() {
        return peerUrls.size() - 1;
    }
}
