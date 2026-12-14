package yalla.policy;

import java.util.List;
import java.util.Optional;

/** An ordered, versioned list of rules. The first rule that matches decides. */
public record RuleSet(String version, List<Rule> rules) {

    public RuleSet {
        rules = List.copyOf(rules);
        long distinctIds = rules.stream().map(Rule::id).distinct().count();
        if (distinctIds != rules.size()) {
            throw new IllegalArgumentException("rule IDs must be unique within a version");
        }
    }

    Optional<Rule> firstMatch(ProposedAction action) {
        return rules.stream().filter(r -> r.matches(action)).findFirst();
    }
}
