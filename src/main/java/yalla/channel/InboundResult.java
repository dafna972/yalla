package yalla.channel;

/** What a channel did with one incoming message. */
public sealed interface InboundResult {

    record Accepted(InboundMessage message) implements InboundResult {
    }

    /** Ignored and logged, never processed: for example, mail from outside the allowlist. */
    record Rejected(String externalId, String reason) implements InboundResult {
    }
}
