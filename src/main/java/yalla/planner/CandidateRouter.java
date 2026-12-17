package yalla.planner;

import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import yalla.approval.ApprovalService;
import yalla.channel.InboundMessage;
import yalla.extract.Extraction;
import yalla.policy.ActionType;
import yalla.policy.ProposedAction;

/**
 * The pipeline step between extraction and the permission engine (ADR 0018, ADR 0028). Each candidate
 * action goes through the planner. A dropped one is counted. A planned one is handed to the approval
 * service, which asks the permission engine and queues the outbox entry, unless no channel can carry it
 * from this message, in which case it is counted as dropped.
 *
 * <p>The planner sees only the candidate's type and the extraction's provenance. The message text is
 * never passed in, so nothing here can change who the action is for.
 */
@Service
public class CandidateRouter {

    private static final Logger log = LoggerFactory.getLogger(CandidateRouter.class);

    /** What happened to one message's candidates. */
    public record Summary(int submitted, int dropped) {
    }

    private final ApprovalService approvals;
    private final ChannelMap channels;
    private final PlannerDrops drops;

    public CandidateRouter(ApprovalService approvals, ChannelMap channels, PlannerDrops drops) {
        this.approvals = approvals;
        this.channels = channels;
        this.drops = drops;
    }

    public Summary route(InboundMessage message, Extraction extraction, Instant now) {
        int submitted = 0;
        int dropped = 0;
        for (Extraction.CandidateAction candidate : extraction.candidateActions()) {
            PlanResult result = Planner.plan(candidate.type(), extraction.provenance());
            if (result instanceof PlanResult.Dropped drop) {
                record(message, drop.type(), drop.reason(), now);
                dropped++;
                continue;
            }
            ProposedAction action = ((PlanResult.Planned) result).action();
            Optional<ChannelMap.Target> target = channels.targetFor(extraction, candidate, action);
            if (target.isEmpty()) {
                record(message, action.type(), "no channel carries this action from this message", now);
                dropped++;
                continue;
            }
            approvals.submit(target.get().channel(), target.get().payloadJson(), action, message.threadId(), now,
                    message.externalId());
            submitted++;
        }
        return new Summary(submitted, dropped);
    }

    private void record(InboundMessage message, ActionType type, String reason, Instant now) {
        log.info("Planner dropped a {} candidate from message {}: {}", type, message.externalId(), reason);
        drops.record(message.externalId(), type, reason, now);
    }
}
