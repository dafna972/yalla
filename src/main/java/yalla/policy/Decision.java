package yalla.policy;

/**
 * The engine's answer, with the rule that produced it, so the audit trail can say
 * exactly why an action ran or waited.
 */
public record Decision(Outcome outcome, String ruleId, String rulesVersion) {
}
