package fr.philo.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ForksTest {

    @Test
    @DisplayName("le philosophe i a les fourchettes i et i+1")
    void ringPair() {
        assertThat(Forks.ringPair(0, 5)).containsExactly(0, 1);
        assertThat(Forks.ringPair(2, 5)).containsExactly(2, 3);
    }

    @Test
    @DisplayName("le dernier philosophe partage la fourchette 0 : la paire est triée (0, N-1)")
    void lastPhilosopherWrapsAround() {
        assertThat(Forks.right(4, 5)).isZero();
        assertThat(Forks.ringPair(4, 5)).containsExactly(0, 4);
    }

    @Test
    @DisplayName("identifiant hors limites refusé")
    void outOfRange() {
        assertThatThrownBy(() -> Forks.ringPair(5, 5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Forks.ringPair(0, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
