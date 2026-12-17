package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class CircuitBreakerTest {

    @Test
    void opensAtTheThresholdAndAllowsCallsAgainAfterTheCooldown() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-17T10:00:00Z"));
        CircuitBreaker breaker = new CircuitBreaker(2, Duration.ofMinutes(5), clock);

        breaker.failure();
        assertThat(breaker.allowsCall()).isTrue();
        breaker.failure();
        assertThat(breaker.allowsCall()).isFalse();

        clock.advance(Duration.ofMinutes(5));
        assertThat(breaker.allowsCall()).isTrue();
    }

    @Test
    void aSuccessClosesTheBreakerAndResetsTheCount() {
        CircuitBreaker breaker = new CircuitBreaker(2, Duration.ofMinutes(5),
                Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));

        breaker.failure();
        breaker.success();
        breaker.failure();

        assertThat(breaker.allowsCall()).isTrue();
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
