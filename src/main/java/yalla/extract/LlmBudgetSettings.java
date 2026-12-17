package yalla.extract;

import java.math.BigDecimal;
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
        int maxInputChars) {
}
