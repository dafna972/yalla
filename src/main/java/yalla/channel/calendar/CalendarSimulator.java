package yalla.channel.calendar;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * An in-memory Google Calendar for local runs and tests. It enforces the two rules
 * Yalla relies on: event IDs must be valid base32hex, and an ID can be used once.
 */
public class CalendarSimulator implements CalendarApi {

    private static final Pattern VALID_ID = Pattern.compile("[a-v0-9]{5,1024}");

    private final Map<String, CalendarEvent> events = new HashMap<>();

    @Override
    public synchronized boolean insertEvent(String calendarId, CalendarEvent event) {
        if (!VALID_ID.matcher(event.id()).matches()) {
            throw new IllegalArgumentException("400: invalid event id " + event.id());
        }
        return events.putIfAbsent(calendarId + "/" + event.id(), event) == null;
    }

    @Override
    public synchronized Optional<CalendarEvent> getEvent(String calendarId, String eventId) {
        return Optional.ofNullable(events.get(calendarId + "/" + eventId));
    }

    public synchronized int eventCount() {
        return events.size();
    }
}
