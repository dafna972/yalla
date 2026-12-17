package yalla.extract;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The daily and monthly spend guard (spec §14, ADR 0022). Spend is estimated from {@code llm_call}:
 * tokens where a provider reported them, otherwise characters divided by the configured proxy. Each
 * check assumes the next call's output is as large as its input, which errs high.
 */
@Component
public class CostGuard implements CallBudget {

    private static final Logger LOG = LoggerFactory.getLogger(CostGuard.class);
    static final BigDecimal ALERT_SHARE = new BigDecimal("0.7");
    private static final BigDecimal MILLION = new BigDecimal("1000000");

    public enum Level { OK, WARNING, BLOCKED }

    public record Check(Level level, String reason) {
    }

    private final JdbcClient jdbc;
    private final LlmBudgetSettings settings;

    public CostGuard(JdbcClient jdbc, LlmBudgetSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Override
    public void beforeCall(int inputChars) {
        Check check = check(Instant.now(), inputChars);
        if (check.level() == Level.BLOCKED) {
            throw new BudgetExceededException(check.reason());
        }
        if (check.level() == Level.WARNING) {
            LOG.warn("LLM spend is near a cap: {}", check.reason());
        }
    }

    /** Decides whether a call of this input size may run at {@code now}. */
    public Check check(Instant now, int inputChars) {
        if (settings.inputUsdPerMillionTokens() == null || settings.outputUsdPerMillionTokens() == null
                || settings.charsPerToken() == null || settings.charsPerToken().signum() <= 0) {
            return new Check(Level.BLOCKED, "provider prices are not configured, so no model call is allowed");
        }
        if (inputChars > settings.maxInputChars()) {
            return new Check(Level.BLOCKED, "input of " + inputChars + " characters is over the per-call limit of "
                    + settings.maxInputChars());
        }

        BigDecimal projected = cost(inputChars, inputChars);
        BigDecimal day = spendSince(now.minus(24, ChronoUnit.HOURS)).add(projected);
        BigDecimal month = spendSince(startOfMonth(now)).add(projected);

        if (day.compareTo(settings.dailyUsd()) > 0) {
            return new Check(Level.BLOCKED, "daily LLM cap of " + settings.dailyUsd() + " USD would be exceeded");
        }
        if (month.compareTo(settings.monthlyUsd()) > 0) {
            return new Check(Level.BLOCKED, "monthly LLM cap of " + settings.monthlyUsd() + " USD would be exceeded");
        }
        if (day.compareTo(settings.dailyUsd().multiply(ALERT_SHARE)) >= 0) {
            return new Check(Level.WARNING, "daily LLM spend has reached 70% of " + settings.dailyUsd() + " USD");
        }
        if (month.compareTo(settings.monthlyUsd().multiply(ALERT_SHARE)) >= 0) {
            return new Check(Level.WARNING, "monthly LLM spend has reached 70% of " + settings.monthlyUsd() + " USD");
        }
        return new Check(Level.OK, "within the caps");
    }

    /** Estimated cost of one call from its input and output sizes in characters. */
    private BigDecimal cost(int inputChars, int outputChars) {
        BigDecimal inputTokens = new BigDecimal(inputChars).divide(settings.charsPerToken(), 0, RoundingMode.CEILING);
        BigDecimal outputTokens = new BigDecimal(outputChars).divide(settings.charsPerToken(), 0, RoundingMode.CEILING);
        return inputTokens.multiply(settings.inputUsdPerMillionTokens())
                .add(outputTokens.multiply(settings.outputUsdPerMillionTokens()))
                .divide(MILLION, 6, RoundingMode.CEILING);
    }

    /** Spend recorded since the given instant, from the rows already written. */
    BigDecimal spendSince(Instant since) {
        return jdbc.sql("""
                        select coalesce(sum(
                                 (coalesce(input_tokens, ceil(input_chars / :cpt))) * :inRate
                               + (coalesce(output_tokens, ceil(coalesce(output_chars, 0) / :cpt))) * :outRate
                               ) / 1000000.0, 0)
                        from llm_call where created_at >= :since
                        """)
                .param("cpt", settings.charsPerToken())
                .param("inRate", settings.inputUsdPerMillionTokens())
                .param("outRate", settings.outputUsdPerMillionTokens())
                .param("since", java.sql.Timestamp.from(since))
                .query(BigDecimal.class)
                .single();
    }

    static Instant startOfMonth(Instant now) {
        return now.atZone(ZoneOffset.UTC).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS).toInstant();
    }
}
