package yalla.extract;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Spend limits for the model (spec §14, ADR 0022). A null price means the provider has not been
 * chosen yet, and the guard then blocks every call.
 */
@ConfigurationProperties(prefix = "yalla.llm")
public record LlmBudgetSettings(
        BigDecimal dailyUsd,
        BigDecimal monthlyUsd,
        BigDecimal inputUsdPerMillionTokens,
        BigDecimal outputUsdPerMillionTokens,
        BigDecimal charsPerToken,
        int maxInputChars,
        int callTimeoutSeconds,
        int jobLeaseSeconds) {

    /** A lease no longer than the call timeout would let a slow call run the job twice (ADR 0023). */
    public LlmBudgetSettings {
        if (callTimeoutSeconds <= 0) {
            throw new IllegalStateException("yalla.llm.call-timeout-seconds must be set and positive");
        }
        if (jobLeaseSeconds <= callTimeoutSeconds) {
            throw new IllegalStateException("yalla.llm.job-lease-seconds (" + jobLeaseSeconds
                    + ") must be longer than yalla.llm.call-timeout-seconds (" + callTimeoutSeconds + ")");
        }
    }

    /** The lease an LLM job is claimed with. */
    public Duration jobLease() {
        return Duration.ofSeconds(jobLeaseSeconds);
    }
}
