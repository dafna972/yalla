package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The LLM job lease must be longer than the call timeout (ADR 0023). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class LlmBudgetSettingsTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    LlmBudgetSettings settings;

    static LlmBudgetSettings withTimings(int timeout, int lease) {
        return new LlmBudgetSettings(BigDecimal.valueOf(5), BigDecimal.valueOf(50), null, null,
                BigDecimal.valueOf(2), 20_000, timeout, lease);
    }

    /** The default from application.yml: 120 seconds, against a 60-second call timeout. */
    @Test
    void theConfiguredLeaseIsTwoMinutesAndLongerThanTheCallTimeout() {
        assertThat(settings.jobLease()).isEqualTo(Duration.ofSeconds(120));
        assertThat(settings.jobLeaseSeconds()).isGreaterThan(settings.callTimeoutSeconds());
    }

    @Test
    void aLeaseNoLongerThanTheCallTimeoutIsRefused() {
        assertThatThrownBy(() -> withTimings(60, 60))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must be longer than");
    }

    @Test
    void aMissingCallTimeoutIsRefused() {
        assertThatThrownBy(() -> withTimings(0, 120))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("call-timeout-seconds");
    }
}
