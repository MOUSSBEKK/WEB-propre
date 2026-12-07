package fr.philo.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LamportClockTest {

    @Test
    @DisplayName("tick() incrémente l'horloge de 1")
    void tickIncrements() {
        LamportClock clock = new LamportClock();
        assertThat(clock.tick()).isEqualTo(1);
        assertThat(clock.tick()).isEqualTo(2);
    }

    @Test
    @DisplayName("réception d'un message plus récent : max(local, distant) + 1")
    void receiveFromTheFuture() {
        LamportClock clock = new LamportClock(3);
        assertThat(clock.onReceive(10)).isEqualTo(11);
    }

    @Test
    @DisplayName("réception d'un message plus ancien : l'horloge locale avance quand même de 1")
    void receiveFromThePast() {
        LamportClock clock = new LamportClock(10);
        assertThat(clock.onReceive(2)).isEqualTo(11);
    }

    @Test
    @DisplayName("causalité : l'événement de réception est toujours postérieur à l'envoi")
    void receiveIsAfterSend() {
        LamportClock sender = new LamportClock(5);
        LamportClock receiver = new LamportClock(0);
        long sentAt = sender.tick();
        long receivedAt = receiver.onReceive(sentAt);
        assertThat(receivedAt).isGreaterThan(sentAt);
    }

    @Test
    @DisplayName("thread-safe : 8 threads x 10 000 ticks = 80 000 sans perte")
    void threadSafe() throws InterruptedException {
        LamportClock clock = new LamportClock();
        int threads = 8;
        int ticksPerThread = 10_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                start.await();
                for (int i = 0; i < ticksPerThread; i++) {
                    clock.tick();
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        assertThat(clock.current()).isEqualTo((long) threads * ticksPerThread);
    }
}
