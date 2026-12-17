package yalla.lineage;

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
import yalla.extract.LlmCall;
import yalla.extract.LlmCallStore;
import yalla.extract.QuarantinedReader;
import yalla.extract.UntrustedText;
import yalla.planner.CandidateRouter;
import yalla.policy.ActionType;
import yalla.policy.Provenance;

/** One message joined to its calls, drops and actions, against real Postgres (ADR 0033). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "yalla.adults=parent.a@example.com,parent.b@example.com")
@Testcontainers
class DecisionLineageTest {

    static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    static final String MESSAGE_ID = "msg-lineage-1";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    CandidateRouter router;

    @Autowired
    LlmCallStore calls;

    @Autowired
    DecisionLineage lineage;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clearTables() {
        jdbc.sql("truncate llm_call, planner_drop, outbox_action restart identity cascade").update();
    }

    @Test
    void oneMessageJoinsItsCallsDropsAndActions() {
        calls.record(new LlmCall(MESSAGE_ID, 1, "claude-opus-5-5", QuarantinedReader.PROMPT_VERSION,
                "hash-in", "hash-out", 100, 50, 10, LlmCall.Outcome.OK, List.of(), 30, 12));
        Extraction extraction = new Extraction(List.of(), List.of(new Extraction.Event(
                new UntrustedText("Example meeting"), LocalDate.of(2026, 12, 21), Optional.of(LocalTime.of(9, 30)),
                Optional.empty(), new UntrustedText("example"))), List.of(), List.of(
                new Extraction.CandidateAction(ActionType.CREATE_EVENT, new UntrustedText("example"),
                        new UntrustedText("example")),
                new Extraction.CandidateAction(ActionType.PAYMENT, new UntrustedText("example"),
                        new UntrustedText("example"))), Provenance.EXTERNAL_CONTENT);

        router.route(new InboundMessage("gmail", MESSAGE_ID, "thread-1", "sender@example.org", "Subject", "Body",
                List.of(), T0), extraction, T0);

        DecisionLineage.Lineage found = lineage.forMessage(MESSAGE_ID);
        assertThat(found.calls()).containsExactly(new DecisionLineage.Call(1, "ok", QuarantinedReader.PROMPT_VERSION));
        assertThat(found.actions()).extracting(DecisionLineage.Action::status, DecisionLineage.Action::provenance)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("AWAITING_APPROVAL", "EXTERNAL_CONTENT"));
        assertThat(found.drops()).extracting(DecisionLineage.Drop::actionType).containsExactly("PAYMENT");
        assertThat(lineage.forMessage("some-other-message").calls()).isEmpty();
    }
}
