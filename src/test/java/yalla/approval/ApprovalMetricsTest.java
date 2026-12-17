package yalla.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The approval metrics query against real Postgres (ADR 0026). Times are passed in, so the durations are exact. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class ApprovalMetricsTest {

    static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    static final String ADULT = "parent.a@example.com";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    ApprovalStore approvals;

    @Autowired
    ApprovalMetrics metrics;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        jdbc.sql("delete from outbox_action").update();
    }

    @Test
    void theMetricsSplitByWhereTheRequestCameFrom() {
        approvals.addAwaitingApproval("gmail", "{\"action\":\"own\"}", false, "thread-own", T0,
                yalla.policy.Provenance.ADULT_INSTRUCTION);
        approvals.addAwaitingApproval("gmail", "{\"action\":\"forwarded\"}", false, "thread-fwd", T0,
                yalla.policy.Provenance.EXTERNAL_CONTENT);
        approvals.addAwaitingApproval("gmail", "{\"action\":\"forwarded2\"}", false, "thread-fwd2", T0,
                yalla.policy.Provenance.EXTERNAL_CONTENT);

        var split = metrics.byProvenance(T0.minusSeconds(60), T0.plusSeconds(60));

        assertThat(split).extracting(ApprovalMetrics.ByProvenance::provenance, ApprovalMetrics.ByProvenance::requests)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("ADULT_INSTRUCTION", 1L),
                        org.assertj.core.groups.Tuple.tuple("EXTERNAL_CONTENT", 2L));
    }

    private long request(String name, Instant at) {
        return approvals.addAwaitingApproval("gmail", "{\"action\":\"" + name + "\"}", false, "thread-" + name, at);
    }

    @Test
    void theSummaryCountsEachOutcomeAndTimesApprovalsFromTheRequest() {
        long approvedFast = request("a", T0);
        approvals.approve(approvedFast, "thread-a", ADULT, T0.plus(Duration.ofMinutes(10)));
        long approvedSlow = request("b", T0);
        approvals.approve(approvedSlow, "thread-b", ADULT, T0.plus(Duration.ofMinutes(30)));
        long rejected = request("c", T0);
        approvals.reject(rejected, "thread-c", ADULT, T0.plus(Duration.ofMinutes(5)));
        request("d", T0); // never decided: expires
        approvals.expire(T0.plus(Duration.ofHours(24).plusMinutes(30))); // expires d (due at 24h), not e (due at 25h)
        request("e", T0.plus(Duration.ofHours(1))); // still awaiting a decision

        ApprovalMetrics.Summary summary = metrics.summary(T0, T0.plus(Duration.ofHours(2)));

        assertThat(summary.requests()).isEqualTo(5);
        assertThat(summary.approved()).isEqualTo(2);
        assertThat(summary.rejected()).isEqualTo(1);
        assertThat(summary.expired()).isEqualTo(1);
        assertThat(summary.pending()).isEqualTo(1);
        assertThat(summary.approvalRate()).contains(0.5); // 2 approved of 4 that ended
        assertThat(summary.medianSeconds()).contains(1200.0); // median of 600 and 1800
        assertThat(summary.p90Seconds()).contains(1680.0);    // 600 + 0.9 * (1800 - 600)
    }

    @Test
    void anEditStartsANewTimeToApprove() {
        long id = request("f", T0);
        approvals.edit(id, "{\"action\":\"f2\"}", "thread-f2", T0.plus(Duration.ofMinutes(20)));
        approvals.approve(id, "thread-f2", ADULT, T0.plus(Duration.ofMinutes(25)));

        ApprovalMetrics.Summary summary = metrics.summary(T0, T0.plus(Duration.ofHours(2)));

        assertThat(summary.edited()).isEqualTo(1);
        assertThat(summary.medianSeconds()).contains(300.0); // from the edit, not from the first request
    }

    @Test
    void requestsOutsideTheWindowAreNotCounted() {
        request("g", T0);

        ApprovalMetrics.Summary later = metrics.summary(T0.plus(Duration.ofHours(3)), T0.plus(Duration.ofHours(4)));

        assertThat(later.requests()).isZero();
        assertThat(later.approvalRate()).isEqualTo(Optional.empty());
        assertThat(later.medianSeconds()).isEqualTo(Optional.empty());
    }
}
