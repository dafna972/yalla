package yalla.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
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
import yalla.channel.InboundMessage;
import yalla.extract.Extraction;
import yalla.extract.UntrustedText;
import yalla.policy.ActionType;
import yalla.policy.Provenance;

/**
 * The candidate router against real Postgres (ADR 0028), with the calendar channel map as it is in production.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "yalla.adults=parent.a@example.com,parent.b@example.com")
@Testcontainers
class CandidateRouterTest {

    static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    static final String MESSAGE_ID = "msg-1";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    CandidateRouter router;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clearTables() {
        jdbc.sql("truncate planner_drop, outbox_action restart identity cascade").update();
    }

    @Test
    void anExternalEventWaitsForApproval() {
        var summary = router.route(message(), extraction(Provenance.EXTERNAL_CONTENT,
                List.of(timedEvent()), candidate(ActionType.CREATE_EVENT)), T0);

        assertThat(summary).isEqualTo(new CandidateRouter.Summary(1, 0));
        assertThat(outboxStatuses()).containsExactly("AWAITING_APPROVAL");
        assertThat(drops()).isEmpty();
    }

    @Test
    void anAdultsEventIsQueuedAsApproved() {
        var summary = router.route(message(), extraction(Provenance.ADULT_INSTRUCTION,
                List.of(timedEvent()), candidate(ActionType.CREATE_EVENT)), T0);

        assertThat(summary).isEqualTo(new CandidateRouter.Summary(1, 0));
        assertThat(outboxStatuses()).containsExactly("APPROVED");
    }

    @Test
    void anEventWithNoTimeIsDroppedAndCounted() {
        var summary = router.route(message(), extraction(Provenance.ADULT_INSTRUCTION,
                List.of(), candidate(ActionType.CREATE_EVENT)), T0);

        assertThat(summary).isEqualTo(new CandidateRouter.Summary(0, 1));
        assertThat(outboxStatuses()).isEmpty();
        assertThat(drops()).containsExactly(ActionType.CREATE_EVENT + " | " + MESSAGE_ID
                + " | no channel carries this action from this message");
    }

    @Test
    void anAdultsEmailIsDroppedBecauseSendsWaitForTheRecipientDecision() {
        var summary = router.route(message(), extraction(Provenance.ADULT_INSTRUCTION,
                List.of(), candidate(ActionType.SEND_EMAIL)), T0);

        assertThat(summary).isEqualTo(new CandidateRouter.Summary(0, 1));
        assertThat(outboxStatuses()).isEmpty();
    }

    @Test
    void aProhibitedActionIsDroppedWithThePlannersReason() {
        var summary = router.route(message(), extraction(Provenance.ADULT_INSTRUCTION,
                List.of(), candidate(ActionType.PAYMENT)), T0);

        assertThat(summary).isEqualTo(new CandidateRouter.Summary(0, 1));
        assertThat(outboxStatuses()).isEmpty();
        assertThat(drops()).containsExactly(ActionType.PAYMENT + " | " + MESSAGE_ID + " | prohibited: "
                + "Yalla never moves money (spec §9)");
    }

    @Test
    void aMixedMessageIsSplitAndEveryCandidateIsAccountedFor() {
        var summary = router.route(message(), extraction(Provenance.EXTERNAL_CONTENT,
                List.of(timedEvent()), candidate(ActionType.CREATE_EVENT), candidate(ActionType.SIGN),
                candidate(ActionType.WRITE_TASK)), T0);

        assertThat(summary).isEqualTo(new CandidateRouter.Summary(1, 2));
        assertThat(outboxStatuses()).containsExactly("AWAITING_APPROVAL");
        assertThat(drops()).hasSize(2);
    }

    private List<String> outboxStatuses() {
        return jdbc.sql("select status from outbox_action where request_for is null order by id").query(String.class).list();
    }

    private List<String> drops() {
        return jdbc.sql("select action_type || ' | ' || message_id || ' | ' || reason from planner_drop order by id")
                .query(String.class).list();
    }

    private static InboundMessage message() {
        return new InboundMessage("gmail", MESSAGE_ID, "thread-1", "parent.a@example.com", "Subject",
                "Body", List.of(), T0);
    }

    private static Extraction.CandidateAction candidate(ActionType type) {
        return new Extraction.CandidateAction(type, new UntrustedText("example action"), new UntrustedText("example"));
    }

    private static Extraction.Event timedEvent() {
        return new Extraction.Event(new UntrustedText("Example meeting"), LocalDate.of(2026, 12, 21),
                Optional.of(LocalTime.of(9, 30)), Optional.empty(), new UntrustedText("example"));
    }

    private static Extraction extraction(Provenance provenance, List<Extraction.Event> events,
                                         Extraction.CandidateAction... candidates) {
        return new Extraction(List.of(), events, List.of(), List.of(candidates), provenance);
    }
}
