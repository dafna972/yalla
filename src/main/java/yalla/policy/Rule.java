package yalla.policy;

import java.util.Set;

/**
 * One row of the rule table. Each attribute set lists the values the rule matches;
 * an empty set matches any value. A rule can only return AUTONOMOUS or APPROVAL:
 * prohibited actions are decided in code before any rule is read.
 */
public record Rule(
        String id,
        Set<ActionType> types,
        Set<RecipientClass> recipients,
        Set<Sensitivity> sensitivities,
        Set<Provenance> provenances,
        Set<Reversibility> reversibilities,
        Outcome outcome) {

    public Rule {
        if (outcome == Outcome.PROHIBITED) {
            throw new IllegalArgumentException("rules can't prohibit; the prohibited list lives in PermissionEngine");
        }
        types = Set.copyOf(types);
        recipients = Set.copyOf(recipients);
        sensitivities = Set.copyOf(sensitivities);
        provenances = Set.copyOf(provenances);
        reversibilities = Set.copyOf(reversibilities);
    }

    boolean matches(ProposedAction action) {
        return accepts(types, action.type())
                && accepts(recipients, action.recipients())
                && accepts(sensitivities, action.sensitivity())
                && accepts(provenances, action.provenance())
                && accepts(reversibilities, action.reversibility());
    }

    private static <T> boolean accepts(Set<T> allowed, T value) {
        return allowed.isEmpty() || allowed.contains(value);
    }

    /** Starts a rule that matches everything; narrow it with the {@code with...} methods. */
    public static Rule of(String id, Outcome outcome) {
        return new Rule(id, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), outcome);
    }

    public Rule withTypes(ActionType... values) {
        return new Rule(id, Set.of(values), recipients, sensitivities, provenances, reversibilities, outcome);
    }

    public Rule withRecipients(RecipientClass... values) {
        return new Rule(id, types, Set.of(values), sensitivities, provenances, reversibilities, outcome);
    }

    public Rule withSensitivities(Sensitivity... values) {
        return new Rule(id, types, recipients, Set.of(values), provenances, reversibilities, outcome);
    }

    public Rule withProvenances(Provenance... values) {
        return new Rule(id, types, recipients, sensitivities, Set.of(values), reversibilities, outcome);
    }
}
