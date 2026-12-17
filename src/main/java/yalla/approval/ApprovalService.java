package yalla.approval;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import yalla.approval.Commands.Control;
import yalla.approval.Commands.Reply;
import yalla.channel.InboundMessage;
import yalla.outbox.OutboxStore;
import yalla.policy.ActionType;
import yalla.policy.Decision;
import yalla.policy.Outcome;
import yalla.policy.PermissionEngine;
import yalla.policy.ProposedAction;
import yalla.policy.RecipientClass;
import yalla.policy.V1Rules;

/**
 * Turns the permission engine's decision into an outbox entry, and handles the adults'
 * replies. Only the two adults on the allowlist can decide, stop or resume. Everything else
 * is left to the rest of the pipeline.
 */
@Service
public class ApprovalService {

    /** What happened to an inbound message. */
    public enum Result { NOT_HANDLED, PAUSED, RESUMED, APPROVED, REJECTED, CANCELLED, REFUSED }

    /** The engine's decision and, unless prohibited, the outbox action it created. */
    public record Submission(Outcome outcome, Optional<Long> actionId) {
    }

    private final PermissionEngine engine = new PermissionEngine(V1Rules.ruleSet());
    private final ApprovalStore approvals;
    private final OutboxStore outbox;
    private final TransactionTemplate tx;
    private final Set<String> adults;

    public ApprovalService(ApprovalStore approvals, OutboxStore outbox, TransactionTemplate tx,
                           @Value("${yalla.adults:}") List<String> adults) {
        this.approvals = approvals;
        this.outbox = outbox;
        this.tx = tx;
        this.adults = adults.stream()
                .filter(a -> !a.isBlank())
                .map(a -> a.strip().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Asks the permission engine what to do with a proposed action, then acts on it.
     * Prohibited actions are never stored. Autonomous actions are queued as approved.
     * Anything else waits for an adult in its own thread.
     */
    public Submission submit(String channel, String payloadJson, ProposedAction action, String threadId, Instant now) {
        return submit(channel, payloadJson, action, threadId, now, null);
    }

    /** As above, recording the channel message the action came from (ADR 0033). */
    public Submission submit(String channel, String payloadJson, ProposedAction action, String threadId, Instant now,
                             String messageId) {
        Decision decision = engine.decide(action);
        boolean leavesFamily = leavesFamily(action);
        return switch (decision.outcome()) {
            case PROHIBITED -> new Submission(Outcome.PROHIBITED, Optional.empty());
            case AUTONOMOUS -> {
                if (leavesFamily) {
                    // Spec §7: every external send waits for approval or a cancel window in V1.
                    throw new IllegalStateException("external sends are never autonomous in V1");
                }
                yield new Submission(Outcome.AUTONOMOUS,
                        Optional.of(outbox.addApproved(channel, payloadJson, now, action.provenance(), messageId)));
            }
            case APPROVAL -> new Submission(Outcome.APPROVAL,
                    Optional.of(approvals.addAwaitingApproval(channel, payloadJson, leavesFamily, threadId, now,
                            action.provenance(), messageId)));
        };
    }

    /** Replaces the payload of a request still awaiting approval. The old thread stops working. */
    public boolean edit(long actionId, String payloadJson, String newThreadId, Instant now) {
        return approvals.edit(actionId, payloadJson, newThreadId, now);
    }

    /**
     * Handles one inbound message. Stop and resume are checked first, then approval replies,
     * and nothing reaches the LLM before that. A reply that is an approval word but not in an
     * open request's thread is refused, so it can't decide anything.
     */
    public Result handleMessage(InboundMessage message, Instant now) {
        String sender = normalizeSender(message.sender());
        if (!adults.contains(sender)) {
            return Result.NOT_HANDLED;
        }
        String text = message.text() == null ? "" : message.text();

        Optional<Control> control = Commands.control(text);
        if (control.isPresent()) {
            return switch (control.get()) {
                case STOP -> {
                    outbox.setPaused(true, sender, now);
                    yield Result.PAUSED;
                }
                case RESUME -> {
                    resume(sender, now);
                    yield Result.RESUMED;
                }
            };
        }

        Optional<Reply> reply = Commands.reply(text);
        if (reply.isEmpty()) {
            return Result.NOT_HANDLED;
        }
        Optional<ApprovalStore.Found> request = approvals.findByThread(message.threadId());
        if (request.isEmpty()) {
            return Result.REFUSED;
        }
        return apply(reply.get(), request.get(), sender, message.threadId(), now);
    }

    /**
     * Moves time forward: requests past their 24 hours expire, and cancel windows that have
     * closed release their sends. Called by the scheduler.
     */
    public void tick(Instant now) {
        approvals.expire(now);
        approvals.releaseElapsedCancelWindows(now);
    }

    /**
     * Lifts the emergency stop and sends stale approved actions back for approval. Both steps
     * commit together, so there is no moment where the stop is lifted but the stale sends are
     * still queued.
     */
    public void resume(String adult, Instant now) {
        tx.executeWithoutResult(status -> {
            outbox.setPaused(false, adult, now);
            approvals.requeueApprovedBefore(now.minus(ApprovalStore.STALE_AFTER), now);
        });
    }

    private Result apply(Reply reply, ApprovalStore.Found request, String adult, String threadId, Instant now) {
        return switch (reply) {
            case APPROVE -> approvals.approve(request.id(), threadId, adult, now) ? Result.APPROVED : Result.REFUSED;
            case REJECT -> approvals.reject(request.id(), threadId, adult, now) ? Result.REJECTED : Result.REFUSED;
            case CANCEL -> "CANCEL_WINDOW".equals(request.status()) && approvals.cancel(request.id(), adult, now)
                    ? Result.CANCELLED : Result.REFUSED;
        };
    }

    /** Anything that leaves the family, except a draft that nobody sends. */
    static boolean leavesFamily(ProposedAction action) {
        boolean outbound = action.recipients() == RecipientClass.ALLOWLISTED
                || action.recipients() == RecipientClass.NEW_EXTERNAL;
        return outbound && action.type() != ActionType.DRAFT_EMAIL;
    }

    private static String normalizeSender(String sender) {
        return sender == null ? "" : sender.strip().toLowerCase(Locale.ROOT);
    }
}
