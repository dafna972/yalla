package yalla.planner;

import java.util.Optional;
import org.springframework.stereotype.Component;
import yalla.extract.Extraction;
import yalla.policy.ProposedAction;

/**
 * The default channel map: nothing is wired yet, so every planned action is counted as dropped. A real
 * mapping replaces this bean when a type gets a payload builder (open-items: channel mapping per type).
 */
@Component
public class NoChannelsWired implements ChannelMap {

    @Override
    public Optional<Target> targetFor(Extraction.CandidateAction candidate, ProposedAction action) {
        return Optional.empty();
    }
}
