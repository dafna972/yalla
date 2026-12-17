package yalla.extract;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Stops calls to the provider after repeated failures (ADR 0022). After {@code threshold} failures in a
 * row, calls are refused for {@code cooldown}. Then one call is allowed through: if it fails, the breaker
 * opens again at once, and if it succeeds, it closes. The clock is injected so the cooldown is testable.
 */
public final class CircuitBreaker {

    private final int threshold;
    private final Duration cooldown;
    private final Clock clock;
    private int failures;
    private Instant openUntil;

    public CircuitBreaker(int threshold, Duration cooldown, Clock clock) {
        if (threshold < 1) {
            throw new IllegalArgumentException("threshold must be at least 1");
        }
        this.threshold = threshold;
        this.cooldown = cooldown;
        this.clock = clock;
    }

    /** True when a call may be made now. */
    public synchronized boolean allowsCall() {
        return openUntil == null || !clock.instant().isBefore(openUntil);
    }

    public synchronized void success() {
        failures = 0;
        openUntil = null;
    }

    public synchronized void failure() {
        failures++;
        if (failures >= threshold) {
            openUntil = clock.instant().plus(cooldown);
        }
    }
}
