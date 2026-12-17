package yalla.outbox;

/** An external system where Yalla causes a side effect, such as WhatsApp, Gmail or Calendar. */
public interface Channel {

    String name();

    /**
     * Performs the side effect. Returns a result when the provider gave a definite
     * answer. Throws when the outcome is unknown, for example on a timeout, because
     * the provider may or may not have acted.
     */
    SendResult send(String idempotencyKey, String payload);

    /** Asks the provider whether the side effect with this key already happened. */
    Lookup lookup(String idempotencyKey);

    sealed interface SendResult {
        /**
         * The provider accepted the action. {@code threadRef} is the conversation the action landed in, when
         * the provider has one. An approval request's thread is bound to it (ADR 0034).
         */
        record Sent(String providerRef, String threadRef) implements SendResult {

            /** A send with no conversation to bind, such as a calendar event. */
            public Sent(String providerRef) {
                this(providerRef, null);
            }
        }

        /** The provider refused, so nothing happened. Final: resending won't help. */
        record Rejected(String reason) implements SendResult {
        }
    }

    sealed interface Lookup {
        record Found(String providerRef) implements Lookup {
        }

        record NotFound() implements Lookup {
        }

        /** The provider can't be asked, so only an adult can decide. */
        record CannotTell() implements Lookup {
        }
    }
}
