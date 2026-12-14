package yalla.outbox;

/**
 * An outbox action taken for dispatch or reconciliation.
 *
 * @param attempt the dispatch attempt number; a state change only applies if the
 *                row is still on this attempt, so a stale dispatcher can't overwrite it
 */
public record OutboxAction(long id, String channel, String payload, int attempt) {

    /**
     * The same key on every attempt, so the provider (or a lookup) can recognize
     * a side effect that already happened. Derived from the action ID only.
     */
    public String idempotencyKey() {
        return "yalla-action-" + id;
    }
}
