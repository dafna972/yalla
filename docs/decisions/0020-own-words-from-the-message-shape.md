# 0020. A direct mail from an adult is the adult's own words, and a forward, a quote or an attachment is external

Status: Accepted (Milestone 5). Supersedes the sentence in ADR 0010 that marks an adult's direct mail as external content until the planner can tell it apart.

## Context

ADR 0010 marked everything the reader extracted as external content, including an adult's direct request, because nothing could tell the two apart. The cost grew with ADR 0019: every task an adult asked for now needed approval, and the review warns that many approvals lead to approving without reading.

The architecture says adults email Yalla directly, or forward mail to it. A forward is needed only for third-party text, such as a school notice, because the school sends that to the parent and not to Yalla. A direct request has no third-party text in it.

## Decision

1. **A message is the adult's own words only if it has no forwarded or quoted text, no attachments, and no "Fwd:", "FW:" or "העבר" in the subject.** Quoted text means lines starting with `>`, a forwarded-message header, or a reply header such as "wrote:" or "כתבה:".
2. **Anything else is external content.** A forward with a note on top is external, as a whole, even though the note is the adult's. Splitting one message into two sources is error-prone, so the fail-safe applies.
3. **The provenance is set by code, from the message's shape.** The model does not see it. The sender check at ingest (ADR 0008) still applies, so the words are trusted only after the sender is confirmed.
4. **Outbound actions keep their approval rules.** The rules for sends to allowlisted or new recipients do not depend on provenance, so an injection in an adult's own mail still cannot send outside the family without approval.

## Consequences

- **Fewer approvals for an adult's own requests.** Direct tasks, shopping items and routines run on their own again, while forwards and attachments still need approval.
- **An injection in an adult's own mail can plant a task that runs.** The injection suite has a case for this (`aPlantedTaskInAnAdultsOwnMailRunsOnItsOwnButStaysInTheFamily`). The risk is accepted because the damage stays inside the family. A compromised adult mailbox is the main exposure.
- **The detector can miss a forward.** A forward that the markers don't catch looks like the adult's own words. The markers are heuristic, so this is the main weakness. Plain-text and quoted-printable forwards are the likeliest misses, and they need more synthetic cases before this is trusted.
- **Attachments always count as external**, even when the note is the adult's. This is deliberate, and it's the easiest rule to explain.
- **The approval rate and time to approve are still not measured**, so the effect of this change on approval volume is unmeasured.
- **Rejected alternative: a model decides who wrote the text.** The model is the thing being defended against, so it cannot make this call.
- **Rejected alternative: treat every message as external.** That is the current cost the review flags.
