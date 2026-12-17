package yalla.outbox;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The outbox guard (ADR 0027). Before any email leaves, every recipient must be one of the two adults.
 * The planner maps an adult's {@code SEND_EMAIL} to INTERNAL without reading an address (ADR 0018), so
 * this check is what stops a planner or model error from mailing a stranger.
 *
 * <p>Fails closed: with no adults configured, every guarded send is refused. A payload that is not a
 * non-empty array of addresses is refused too, because the Gmail channel would otherwise send to nobody
 * or to something unexpected.
 */
@Component
public class RecipientGuard {

    /** Channels whose payloads name recipients in a {@code to} array. Other channels are not guarded here. */
    static final Set<String> GUARDED_CHANNELS = Set.of("gmail");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Set<String> adults;

    public RecipientGuard(@Value("${yalla.adults:}") String adults) {
        this.adults = Arrays.stream(adults.split(","))
                .map(a -> a.trim().toLowerCase(Locale.ROOT))
                .filter(a -> !a.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** The reason the send is refused, or empty when it may go ahead. */
    public Optional<String> refusal(String channel, String payloadJson) {
        if (!GUARDED_CHANNELS.contains(channel)) {
            return Optional.empty();
        }
        if (adults.isEmpty()) {
            return Optional.of("outbox guard: no adults configured, so no email may be sent");
        }
        JsonNode to;
        try {
            to = JSON.readTree(payloadJson).path("to");
        } catch (RuntimeException e) {
            return Optional.of("outbox guard: payload is not readable JSON");
        }
        if (!to.isArray() || to.isEmpty()) {
            return Optional.of("outbox guard: no recipient list");
        }
        for (JsonNode recipient : to) {
            if (!recipient.isString()) {
                return Optional.of("outbox guard: recipient is not an address");
            }
            String address = recipient.asString().trim().toLowerCase(Locale.ROOT);
            if (!adults.contains(address)) {
                return Optional.of("outbox guard: recipient is not one of the adults");
            }
        }
        return Optional.empty();
    }
}
