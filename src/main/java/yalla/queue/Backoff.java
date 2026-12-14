package yalla.queue;

import java.time.Duration;
import java.util.function.DoubleSupplier;

/**
 * Exponential backoff with full jitter. The ceiling doubles with each attempt, up
 * to {@code cap}, and the actual delay is a random point between zero and that
 * ceiling. The randomness spreads retries out, so many jobs that failed together
 * (say, while a provider was down) don't all retry at the same moment.
 *
 * @param jitter returns a value in [0, 1); tests pass a fixed value to get exact delays
 */
public record Backoff(Duration base, Duration cap, DoubleSupplier jitter) {

    /** 10s, 20s, 40s... up to one hour, before jitter. */
    public static Backoff standard() {
        return new Backoff(Duration.ofSeconds(10), Duration.ofHours(1), Math::random);
    }

    /** The delay before retrying a job whose attempt number {@code failedAttempt} just failed. */
    public Duration delayAfter(int failedAttempt) {
        // Shift by at most 30, so a high attempt count can't overflow the multiplier.
        long multiplier = 1L << Math.min(failedAttempt - 1, 30);
        Duration ceiling = base.multipliedBy(multiplier);
        if (ceiling.compareTo(cap) > 0) {
            ceiling = cap;
        }
        return Duration.ofMillis((long) (ceiling.toMillis() * jitter.getAsDouble()));
    }
}
