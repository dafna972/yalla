package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The daily and monthly spend guard (ADR 0022), against real Postgres. Prices are set here so the
 * arithmetic is visible: $1 per million input tokens and $2 per million output tokens, two characters
 * per token, a $5 daily cap and a $50 monthly cap.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "yalla.llm.daily-usd=5",
        "yalla.llm.monthly-usd=50",
        "yalla.llm.input-usd-per-million-tokens=1",
        "yalla.llm.output-usd-per-million-tokens=2",
        "yalla.llm.chars-per-token=2",
        "yalla.llm.max-input-chars=20000"})
@Testcontainers
class CostGuardTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");

    @Autowired
    CostGuard guard;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        jdbc.sql("truncate llm_call").update();
    }

    /** Inserts a call whose tokens were reported, so its cost is exact: input tokens at $1/M and output at $2/M. */
    void spend(Instant when, long inputTokens, long outputTokens) {
        jdbc.sql("""
                        insert into llm_call (created_at, message_id, attempt, model, prompt_version, input_hash,
                                              input_chars, latency_ms, outcome, input_tokens, output_tokens)
                        values (:when, 'm', 1, 'x', 'v', 'h', 1, 1, 'ok', :in, :out)
                        """)
                .param("when", java.sql.Timestamp.from(when))
                .param("in", inputTokens)
                .param("out", outputTokens)
                .update();
    }

    @Test
    void aSmallCallOnAQuietDayIsAllowed() {
        assertThat(guard.check(NOW, 1000).level()).isEqualTo(CostGuard.Level.OK);
    }

    @Test
    void theDailyCapBlocksTheCallThatWouldExceedIt() {
        // $4.999 spent today. A 1,000-character call costs about $0.0015, which takes the day past $5.
        spend(NOW.minusSeconds(3600), 4_999_000, 0);

        CostGuard.Check check = guard.check(NOW, 1000);

        assertThat(check.level()).isEqualTo(CostGuard.Level.BLOCKED);
        assertThat(check.reason()).contains("daily");
    }

    @Test
    void theDailyWindowIsRolling24Hours() {
        // Spend from 25 hours ago does not count against today.
        spend(NOW.minusSeconds(25 * 3600), 4_990_000, 0);

        assertThat(guard.check(NOW, 1000).level()).isEqualTo(CostGuard.Level.OK);
    }

    @Test
    void theMonthlyCapCountsEverythingSinceTheStartOfTheMonth() {
        // $49.999 earlier this month, but not today, so the daily cap is untouched and the monthly one is not.
        spend(NOW.minusSeconds(3 * 24 * 3600), 49_999_000, 0);

        CostGuard.Check check = guard.check(NOW, 1000);

        assertThat(check.level()).isEqualTo(CostGuard.Level.BLOCKED);
        assertThat(check.reason()).contains("monthly");
    }

    @Test
    void spendBeforeThisMonthDoesNotCountAgainstTheMonthlyCap() {
        spend(Instant.parse("2026-11-30T23:00:00Z"), 49_999_000, 0);

        assertThat(guard.check(NOW, 1000).level()).isEqualTo(CostGuard.Level.OK);
    }

    @Test
    void theGuardWarnsAtSeventyPercentOfTheDailyCap() {
        spend(NOW.minusSeconds(3600), 3_500_000, 0); // $3.50, which is 70% of $5

        assertThat(guard.check(NOW, 1000).level()).isEqualTo(CostGuard.Level.WARNING);
    }

    @Test
    void aCallOverThePerCallInputLimitIsBlockedWithoutCountingSpend() {
        CostGuard.Check check = guard.check(NOW, 20_001);

        assertThat(check.level()).isEqualTo(CostGuard.Level.BLOCKED);
        assertThat(check.reason()).contains("per-call limit");
    }

    /** Estimated spend for rows that have no reported token counts uses characters and the proxy rate. */
    @Test
    void rowsWithoutTokenCountsAreEstimatedFromCharacters() {
        jdbc.sql("""
                        insert into llm_call (created_at, message_id, attempt, model, prompt_version, input_hash,
                                              input_chars, output_chars, latency_ms, outcome)
                        values (:when, 'm', 1, 'x', 'v', 'h', 9000000, 0, 1, 'ok')
                        """)
                .param("when", java.sql.Timestamp.from(NOW.minusSeconds(60)))
                .update();

        // 9,000,000 characters at 2 characters per token is 4,500,000 tokens, which is $4.50 at $1/M.
        assertThat(guard.spendSince(NOW.minusSeconds(3600))).isEqualByComparingTo(new BigDecimal("4.5"));
    }
}
