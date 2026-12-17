package yalla.outbox;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import yalla.outbox.Channel.Lookup;
import yalla.outbox.Channel.SendResult;

/**
 * Performs outbox actions and recovers from crashes mid-dispatch. Deliberately not
 * {@code @Transactional}: each state change commits on its own, and no database
 * transaction is held open while waiting on an external call.
 */
@Service
public class Dispatcher {

    private final OutboxStore store;
    private final Map<String, Channel> channels;
    private final RecipientGuard guard;

    public Dispatcher(OutboxStore store, List<Channel> channels, RecipientGuard guard) {
        this.store = store;
        this.channels = channels.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
        this.guard = guard;
    }

    /**
     * Sends one approved action. Returns false if it wasn't APPROVED, for example
     * because another dispatcher took it first.
     */
    public boolean dispatch(long actionId) {
        // The emergency stop: nothing new leaves while paused. Actions already DISPATCHING finish.
        if (store.isPaused()) {
            return false;
        }
        var claimed = store.startDispatch(actionId);
        if (claimed.isEmpty()) {
            return false;
        }
        OutboxAction action = claimed.get();

        // The outbox guard (ADR 0027): a refused action is final and the provider is never called.
        Optional<String> refusal = guard.refusal(action.channel(), action.payload());
        if (refusal.isPresent()) {
            store.recordFailed(action, refusal.get());
            return true;
        }

        SendResult result;
        try {
            result = channelFor(action).send(action.idempotencyKey(), action.payload());
        } catch (RuntimeException e) {
            // The provider may or may not have acted: record that, never guess.
            store.recordUnknown(action, e.toString());
            return true;
        }

        switch (result) {
            case SendResult.Sent sent -> store.recordSent(action, sent.providerRef(), sent.threadRef());
            case SendResult.Rejected rejected -> store.recordFailed(action, rejected.reason());
        }
        return true;
    }

    /**
     * Runs on startup and periodically. Actions stuck in DISPATCHING become UNKNOWN;
     * each UNKNOWN action is then checked with its provider, never resent blindly.
     */
    public void recover(Duration staleAfter) {
        store.markStaleDispatchesUnknown(staleAfter);
        for (OutboxAction action : store.findUnknown()) {
            switch (channelFor(action).lookup(action.idempotencyKey())) {
                case Lookup.Found found -> store.recordSent(action, found.providerRef());
                case Lookup.NotFound notFound -> store.releaseForRetry(action);
                case Lookup.CannotTell cannotTell -> {
                    // Stays UNKNOWN until an adult decides (approval flow, milestone 6).
                }
            }
        }
    }

    private Channel channelFor(OutboxAction action) {
        Channel channel = channels.get(action.channel());
        if (channel == null) {
            throw new IllegalStateException("No channel named " + action.channel());
        }
        return channel;
    }
}
