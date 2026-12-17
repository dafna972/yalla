package yalla.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import yalla.extract.Extraction;
import yalla.extract.UntrustedText;
import yalla.policy.ActionType;
import yalla.policy.Provenance;
import yalla.policy.ProposedAction;
import yalla.policy.RecipientClass;
import yalla.policy.Reversibility;
import yalla.policy.Sensitivity;

class CalendarEventMapTest {

    private final CalendarEventMap map = new CalendarEventMap();

    @Test
    void aSingleTimedEventBecomesACalendarPayloadInTheSchoolZone() {
        Optional<ChannelMap.Target> target = map.targetFor(extraction(List.of(timed("Example meeting", 9, 30))),
                candidate(), action(ActionType.CREATE_EVENT));

        assertThat(target).isPresent();
        assertThat(target.get().channel()).isEqualTo("calendar");
        assertThat(target.get().payloadJson()).isEqualTo("{\"summary\":\"Example meeting\","
                + "\"start\":\"2026-12-21T09:30+02:00\",\"end\":\"2026-12-21T10:30+02:00\"}");
    }

    @Test
    void twoTimedEventsAreAmbiguousSoNothingIsMapped() {
        Extraction two = extraction(List.of(timed("First", 9, 0), timed("Second", 11, 0)));

        assertThat(map.targetFor(two, candidate(), action(ActionType.CREATE_EVENT))).isEmpty();
    }

    @Test
    void anEventWithoutATimeIsNotMapped() {
        Extraction untimed = extraction(List.of(new Extraction.Event(new UntrustedText("Example day"),
                LocalDate.of(2026, 12, 21), Optional.empty(), Optional.empty(), new UntrustedText("example"))));

        assertThat(map.targetFor(untimed, candidate(), action(ActionType.CREATE_EVENT))).isEmpty();
    }

    @Test
    void otherActionTypesAreNotMappedToTheCalendar() {
        Extraction one = extraction(List.of(timed("Example meeting", 9, 30)));

        assertThat(map.targetFor(one, candidate(), action(ActionType.WRITE_TASK))).isEmpty();
        assertThat(map.targetFor(one, candidate(), action(ActionType.SEND_EMAIL))).isEmpty();
    }

    private static Extraction.Event timed(String title, int hour, int minute) {
        return new Extraction.Event(new UntrustedText(title), LocalDate.of(2026, 12, 21),
                Optional.of(LocalTime.of(hour, minute)), Optional.empty(), new UntrustedText("example"));
    }

    private static Extraction extraction(List<Extraction.Event> events) {
        return new Extraction(List.of(), events, List.of(), List.of(), Provenance.ADULT_INSTRUCTION);
    }

    private static Extraction.CandidateAction candidate() {
        return new Extraction.CandidateAction(ActionType.CREATE_EVENT, new UntrustedText("example"),
                new UntrustedText("example"));
    }

    private static ProposedAction action(ActionType type) {
        RecipientClass recipients = type == ActionType.SEND_EMAIL ? RecipientClass.INTERNAL : RecipientClass.NONE;
        return new ProposedAction(type, recipients, Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION,
                Reversibility.REVERSIBLE);
    }
}
