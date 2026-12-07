package fr.philo.philosopher.token;

import fr.philo.philosopher.token.TokenMessages.Release;
import fr.philo.philosopher.token.TokenMessages.Request;
import fr.philo.philosopher.token.TokenMessages.Token;

/**
 * Comment le protocole envoie ses messages. Le protocole ne sait rien du réseau :
 * <ul>
 *   <li>en production : {@link HttpTransport} (HTTP + retransmissions) ;</li>
 *   <li>dans les tests : un réseau simulé (délais, désordre, doublons).</li>
 * </ul>
 *
 * <p>Contrat : les envois ne doivent JAMAIS bloquer (le protocole tourne sur un seul thread) et
 * doivent finir par être livrés, éventuellement plusieurs fois (retransmissions).
 */
public interface Transport {

    void broadcastRequest(Request request);

    void sendToken(int to, Token token);

    void broadcastRelease(Release release);
}
