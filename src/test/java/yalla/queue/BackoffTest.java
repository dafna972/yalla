package yalla.queue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Plain unit test: backoff is pure arithmetic, so it needs no database or Spring. */
class BackoffTest {

    private static final Duration BASE = Duration.ofSeconds(10);
    private static final Duration CAP = Duration.ofHours(1);

    @Test
    void ceilingDoublesWithEachAttempt() {
        Backoff atCeiling = new Backoff(BASE, CAP, () -> 1.0);

        assertThat(atCeiling.delayAfter(1)).isEqualTo(Duration.ofSeconds(10));
        assertThat(atCeiling.delayAfter(2)).isEqualTo(Duration.ofSeconds(20));
        assertThat(atCeiling.delayAfter(3)).isEqualTo(Duration.ofSeconds(40));
    }

    @Test
    void delayNeverExceedsTheCapEvenAfterManyAttempts() {
        Backoff atCeiling = new Backoff(BASE, CAP, () -> 1.0);

        assertThat(atCeiling.delayAfter(12)).isEqualTo(CAP);
        assertThat(atCeiling.delayAfter(1_000)).isEqualTo(CAP);
    }

    @Test
    void jitterPicksAPointBetweenZeroAndTheCeiling() {
        assertThat(new Backoff(BASE, CAP, () -> 0.0).delayAfter(3)).isEqualTo(Duration.ZERO);
        assertThat(new Backoff(BASE, CAP, () -> 0.5).delayAfter(3)).isEqualTo(Duration.ofSeconds(20));
    }
}
