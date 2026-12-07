package fr.philo.philosopher.chaos;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@DisplayName("Partie 4 — filtre d'injection de pannes")
class ChaosFilterTest {

    private final ChaosFilter filter = new ChaosFilter();

    private MockHttpServletResponse call(String method, String path, FilterChain chain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    @DisplayName("sans panne, le message passe")
    void passThrough() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        assertThat(call("POST", "/protocol/token", chain).getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @Test
    @DisplayName("philosophe indisponible : 503 et le message n'atteint pas le protocole")
    void down() throws Exception {
        filter.apply(new ChaosSettings(true, 0, 0));
        FilterChain chain = mock(FilterChain.class);
        assertThat(call("POST", "/protocol/token", chain).getStatus()).isEqualTo(503);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("les autres URL (statut, chaos) ne sont jamais perturbées")
    void otherPathsUntouched() throws Exception {
        filter.apply(new ChaosSettings(true, 0, 0));
        FilterChain chain = mock(FilterChain.class);
        assertThat(call("POST", "/chaos", chain).getStatus()).isEqualTo(200);
        assertThat(call("GET", "/protocol/state", chain).getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("lenteur : le message est retardé")
    void delay() throws Exception {
        filter.apply(new ChaosSettings(false, 150, 0));
        long start = System.currentTimeMillis();
        call("POST", "/protocol/request", mock(FilterChain.class));
        assertThat(System.currentTimeMillis() - start).isGreaterThanOrEqualTo(150);
    }

    @Test
    @DisplayName("réglage invalide refusé")
    void invalidSettings() {
        assertThatThrownBy(() -> new ChaosSettings(false, 0, 1.5)).isInstanceOf(IllegalArgumentException.class);
    }
}
