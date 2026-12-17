package yalla.planner;

import java.util.Optional;
import yalla.extract.Extraction;
import yalla.policy.ProposedAction;

/**
 * Says which channel carries a planned action, and what its payload is (ADR 0028). The planner decides
 * what an action may do; this decides how it is carried out. An empty answer means no channel can carry
 * the action from this message, and it is counted as dropped rather than queued with nowhere to go.
 */
public interface ChannelMap {

    /** The outbox channel name and the JSON payload that channel reads. */
    record Target(String channel, String payloadJson) {
    }

    Optional<Target> targetFor(Extraction extraction, Extraction.CandidateAction candidate, ProposedAction action);
}
