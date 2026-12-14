package yalla.policy;

import java.util.EnumSet;
import java.util.Set;

/**
 * Decides whether an action may run on its own, needs an adult's approval, or is never
 * allowed. Plain code with no LLM involved: the model can propose an action, but only
 * this class decides what happens to it.
 */
public class PermissionEngine {

    /** Never allowed, whatever the rules say. Kept in code so no rule or setting can unlock them. */
    static final Set<ActionType> PROHIBITED = EnumSet.of(
            ActionType.PAYMENT,
            ActionType.PURCHASE,
            ActionType.TRANSFER,
            ActionType.AGREE_TO_FINANCIAL_TERMS,
            ActionType.SIGN);

    static final String PROHIBITED_RULE = "prohibited";
    static final String PROHIBITED_VERSION = "code";
    static final String DEFAULT_RULE = "default-approval";

    private final RuleSet rules;

    public PermissionEngine(RuleSet rules) {
        this.rules = rules;
    }

    public Decision decide(ProposedAction action) {
        if (PROHIBITED.contains(action.type())) {
            return new Decision(Outcome.PROHIBITED, PROHIBITED_RULE, PROHIBITED_VERSION);
        }
        return rules.firstMatch(action)
                .map(rule -> new Decision(rule.outcome(), rule.id(), rules.version()))
                .orElseGet(() -> new Decision(Outcome.APPROVAL, DEFAULT_RULE, rules.version()));
    }
}
