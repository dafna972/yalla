package yalla.planner;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import yalla.channel.calendar.CalendarChannel;
import yalla.extract.Extraction;
import yalla.extract.QuarantinedReader;
import yalla.policy.ActionType;
import yalla.policy.ProposedAction;

/**
 * Carries a planned {@code CREATE_EVENT} to the family calendar (ADR 0029). A candidate action names no
 * date, so the event comes from the extraction's dated events, and only when that choice is unambiguous:
 * the message must hold exactly one event with a start time. Anything else is left unmapped and counted.
 *
 * <p>The end time is the start plus {@link #DEFAULT_LENGTH}. The extraction has no end time, and a
 * default is stated here rather than invented per message.
 */
@Component
public class CalendarEventMap implements ChannelMap {

    /** Length given to every event created from a message, since the extraction carries no end time. */
    static final Duration DEFAULT_LENGTH = Duration.ofHours(1);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public Optional<Target> targetFor(Extraction extraction, Extraction.CandidateAction candidate,
                                      ProposedAction action) {
        if (action.type() != ActionType.CREATE_EVENT) {
            return Optional.empty();
        }
        List<Extraction.Event> timed = extraction.events().stream()
                .filter(e -> e.startTime().isPresent())
                .toList();
        if (timed.size() != 1) {
            return Optional.empty();
        }
        Extraction.Event event = timed.get(0);
        OffsetDateTime start = start(event.date(), event.startTime().get());
        String payload = JSON.writeValueAsString(new Payload(event.title().value(), start.toString(),
                start.plus(DEFAULT_LENGTH).toString()));
        return Optional.of(new Target(CalendarChannel.NAME, payload));
    }

    /** The calendar channel's payload (see {@code CalendarChannel.send}). */
    record Payload(String summary, String start, String end) {
    }

    static OffsetDateTime start(LocalDate date, LocalTime time) {
        return date.atTime(time).atZone(QuarantinedReader.SCHOOL_ZONE).toOffsetDateTime();
    }
}
