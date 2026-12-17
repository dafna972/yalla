# 0029. A planned event goes to the calendar only when the message holds exactly one timed event

Status: Accepted (Milestone 8 work)

## Context

ADR 0028 left planned actions with no channel to carry them. A candidate action names only a type, a description and a source, so it has no date, time or title to build a calendar payload from. The extraction already holds dated events with a title, a date and an optional start time, and those are the only structured event data Yalla has.

Stage 1 has one channel that can carry an event, the Family calendar, and it has no client wired in. Without a bean, the dispatcher would fail any calendar action with "No channel named calendar".

## Decision

1. **`CalendarEventMap` maps `CREATE_EVENT` only, and only from the extraction's events.** The mapping uses the one event in the message that has a start time. If there are zero, or two or more, nothing is mapped, and the router counts the action as a drop. Picking one of several would be a guess about which event the adult meant.
2. **The end time is the start plus one hour.** The extraction carries no end time. The length is a single constant, `DEFAULT_LENGTH`, so every event has the same length and the choice is visible in one place.
3. **Times are in the school's zone.** The date and time are read in `Asia/Jerusalem`, the same zone as date resolution (ADR 0014).
4. **The calendar channel is wired to the simulator.** `CalendarConfig` provides the `CalendarApi` bean as `CalendarSimulator`, and the channel as `calendar`, with the calendar ID from `yalla.calendar-id` (default `family`). Stage 2 replaces the API bean only.
5. **Every other type stays unmapped.** Tasks, shopping lists, routines, Drive, profile updates, event edits and deletes, and email sends have no channel in Stage 1. They are counted as drops. Email sends wait for the recipient decision (open-items, decision 1), so the router does not send them.
6. **The reason is generic.** A drop says "no channel carries this action from this message", because the same reason covers a missing type and an ambiguous message.

## Consequences

- An adult's event request is created on the calendar, and an external one waits for approval (ADR 0011). Both are tested against the simulator path.
- A message with two events creates nothing. The adults see it in the drop count, and the approval flow does not guess.
- Titles come from untrusted text. They go into the calendar summary as data. The planner still decides whether the event is allowed.
- A candidate action is not linked to a specific event. If the extraction ever returns several timed events, a link is needed, and this decision is revisited then.
- Rejected alternative: add structured fields to the candidate action. That changes the extraction prompt and its recordings (ADR 0015), and it is not needed for a single event.
- Rejected alternative: default to the first timed event. It would silently pick one of several.

Related: [ADR 0007](0007-provider-interfaces-and-simulators.md), [ADR 0014](0014-date-resolution-against-receive-day.md), [ADR 0028](0028-candidate-router-counts-every-drop.md).
