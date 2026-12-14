package yalla.channel.calendar;

import java.time.OffsetDateTime;
import java.util.Optional;

/** The Google Calendar calls Yalla makes, on the Family calendar it owns. */
public interface CalendarApi {

    /**
     * Creates the event with Yalla's chosen ID. Returns false if an event with that
     * ID already exists (Google answers 409 Conflict), so nothing was created.
     */
    boolean insertEvent(String calendarId, CalendarEvent event);

    Optional<CalendarEvent> getEvent(String calendarId, String eventId);

    record CalendarEvent(String id, String summary, OffsetDateTime start, OffsetDateTime end) {
    }
}
