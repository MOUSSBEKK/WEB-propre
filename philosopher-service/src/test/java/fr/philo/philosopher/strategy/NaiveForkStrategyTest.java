package fr.philo.philosopher.strategy;

import fr.philo.philosopher.config.PhilosopherProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NaiveForkStrategyTest {

    private PhilosopherProperties props(int id) {
        PhilosopherProperties props = new PhilosopherProperties();
        props.setId(id);
        props.setCount(5);
        props.setPollMs(1);
        return props;
    }

    @Test
    @DisplayName("demande la gauche (en réessayant tant qu'elle est prise), PUIS la droite")
    void leftThenRight() throws InterruptedException {
        SupervisorClient supervisor = mock(SupervisorClient.class);
        when(supervisor.isAvailable(1)).thenReturn(false, true);
        when(supervisor.take(1, 1)).thenReturn(true);
        when(supervisor.isAvailable(2)).thenReturn(true);
        when(supervisor.take(2, 1)).thenReturn(true);

        List<Integer> forks = new NaiveForkStrategy(props(1), supervisor).acquire();

        assertThat(forks).containsExactly(1, 2);
        InOrder order = inOrder(supervisor);
        order.verify(supervisor, times(2)).isAvailable(1); // occupée, puis libre
        order.verify(supervisor).take(1, 1);
        order.verify(supervisor).isAvailable(2);
        order.verify(supervisor).take(2, 1);
    }

    @Test
    @DisplayName("le dernier philosophe prend d'abord sa gauche (4) puis la fourchette 0")
    void lastPhilosopher() throws InterruptedException {
        SupervisorClient supervisor = mock(SupervisorClient.class);
        when(supervisor.isAvailable(4)).thenReturn(true);
        when(supervisor.take(4, 4)).thenReturn(true);
        when(supervisor.isAvailable(0)).thenReturn(true);
        when(supervisor.take(0, 4)).thenReturn(true);

        assertThat(new NaiveForkStrategy(props(4), supervisor).acquire()).containsExactly(4, 0);
    }

    @Test
    @DisplayName("rend les deux fourchettes")
    void release() {
        SupervisorClient supervisor = mock(SupervisorClient.class);
        new NaiveForkStrategy(props(2), supervisor).release(List.of(2, 3));
        verify(supervisor).release(2, 2);
        verify(supervisor).release(3, 2);
    }
}
