package yalla.channel.calendar;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Locale;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import yalla.outbox.Channel;

/**
 * Creates events on the Family calendar through the outbox. The event ID is derived
 * from the action's idempotency key, so the same action can never create two events:
 * a retry gets "already exists", and a lookup after a crash finds the event by ID.
 */
public class CalendarChannel implements Channel {

    public static final String NAME = "calendar";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final char[] BASE32HEX = "0123456789abcdefghijklmnopqrstuv".toCharArray();

    private final CalendarApi api;
    private final String calendarId;

    public CalendarChannel(CalendarApi api, String calendarId) {
        this.api = api;
        this.calendarId = calendarId;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** Payload: {"summary": "...", "start": ISO-8601 with offset, "end": ...}. */
    @Override
    public SendResult send(String idempotencyKey, String payload) {
        JsonNode p = JSON.readTree(payload);
        String eventId = eventId(idempotencyKey);
        api.insertEvent(calendarId, new CalendarApi.CalendarEvent(
                eventId,
                p.path("summary").asString(),
                OffsetDateTime.parse(p.path("start").asString()),
                OffsetDateTime.parse(p.path("end").asString())));
        // Created now or already there from an earlier attempt: either way the event exists once.
        return new SendResult.Sent(eventId);
    }

    @Override
    public Lookup lookup(String idempotencyKey) {
        return api.getEvent(calendarId, eventId(idempotencyKey))
                .<Lookup>map(event -> new Lookup.Found(event.id()))
                .orElseGet(Lookup.NotFound::new);
    }

    /**
     * Google only accepts event IDs of 5–1024 characters from a–v and 0–9 (base32hex).
     * The key "yalla-action-12" has letters outside that range and a hyphen, so it is
     * encoded rather than used as is.
     */
    static String eventId(String idempotencyKey) {
        byte[] bytes = idempotencyKey.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte b : bytes) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                out.append(BASE32HEX[(buffer >> (bits - 5)) & 31]);
                bits -= 5;
            }
        }
        if (bits > 0) {
            out.append(BASE32HEX[(buffer << (5 - bits)) & 31]);
        }
        return out.toString();
    }
}
