package yalla.extract;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import yalla.policy.ActionType;
import yalla.policy.Provenance;

/**
 * What the quarantined reader found in one message: facts, dated events, tasks and
 * candidate actions. Every item quotes the part of the message it came from. Free text
 * stays {@link UntrustedText}. Provenance is set by code, never by the model.
 */
public record Extraction(
        List<Fact> facts,
        List<Event> events,
        List<Task> tasks,
        List<CandidateAction> candidateActions,
        Provenance provenance) {

    public Extraction {
        facts = List.copyOf(facts);
        events = List.copyOf(events);
        tasks = List.copyOf(tasks);
        candidateActions = List.copyOf(candidateActions);
    }

    public record Fact(UntrustedText text, UntrustedText source) {
    }

    public record Event(UntrustedText title, LocalDate date, Optional<LocalTime> startTime,
                        Optional<UntrustedText> location, UntrustedText source) {
    }

    public record Task(UntrustedText title, Optional<LocalDate> dueDate, UntrustedText source) {
    }

    /** A suggestion only. The planner turns it into a proposed action, and the permission engine decides. */
    public record CandidateAction(ActionType type, UntrustedText description, UntrustedText source) {
    }
}
