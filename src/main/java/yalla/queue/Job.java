package yalla.queue;

/**
 * A job claimed by a worker.
 *
 * @param attempt the claim's attempt number; it also identifies this claim, so a
 *                worker whose lease expired can't complete a job someone else re-claimed
 */
public record Job(long id, String type, String payload, int attempt) {
}
