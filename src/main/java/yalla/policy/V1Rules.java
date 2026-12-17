package yalla.policy;

import static yalla.policy.ActionType.CREATE_EVENT;
import static yalla.policy.ActionType.DELETE_EVENT;
import static yalla.policy.ActionType.DRAFT_EMAIL;
import static yalla.policy.ActionType.EDIT_RECURRING_SERIES;
import static yalla.policy.ActionType.SAVE_TO_DRIVE;
import static yalla.policy.ActionType.SEND_EMAIL;
import static yalla.policy.ActionType.UPDATE_OTHER_EVENT;
import static yalla.policy.ActionType.UPDATE_OWN_EVENT;
import static yalla.policy.ActionType.UPDATE_PROFILE;
import static yalla.policy.ActionType.WRITE_ROUTINE;
import static yalla.policy.ActionType.WRITE_SHOPPING_LIST;
import static yalla.policy.ActionType.WRITE_TASK;
import static yalla.policy.Outcome.APPROVAL;
import static yalla.policy.Outcome.AUTONOMOUS;
import static yalla.policy.Provenance.ADULT_INSTRUCTION;
import static yalla.policy.Provenance.EXTERNAL_CONTENT;
import static yalla.policy.RecipientClass.ALLOWLISTED;
import static yalla.policy.RecipientClass.INTERNAL;
import static yalla.policy.RecipientClass.NEW_EXTERNAL;
import static yalla.policy.RecipientClass.NONE;
import static yalla.policy.Sensitivity.SENSITIVE;

import java.util.List;

/**
 * The V1 decision table from spec §7. Order matters: the first match decides, so the
 * stricter rules come first. Anything no rule covers needs approval.
 */
public final class V1Rules {

    public static final String VERSION = "v1.1";

    private V1Rules() {
    }

    public static RuleSet ruleSet() {
        return new RuleSet(VERSION, List.of(
                // Kept separate from the general external-email rule so it still holds
                // if external sends ever become autonomous (spec: stays approval-only after V1.1).
                Rule.of("sensitive-message-outside", APPROVAL)
                        .withTypes(SEND_EMAIL).withRecipients(ALLOWLISTED, NEW_EXTERNAL).withSensitivities(SENSITIVE),
                Rule.of("external-email", APPROVAL)
                        .withTypes(SEND_EMAIL).withRecipients(ALLOWLISTED, NEW_EXTERNAL),
                Rule.of("email-adult", AUTONOMOUS)
                        .withTypes(SEND_EMAIL).withRecipients(INTERNAL),
                Rule.of("draft-email", AUTONOMOUS)
                        .withTypes(DRAFT_EMAIL),

                // An event with attendees sends invitations, which are outbound messages.
                Rule.of("event-invitations", APPROVAL)
                        .withTypes(CREATE_EVENT, UPDATE_OWN_EVENT, UPDATE_OTHER_EVENT, EDIT_RECURRING_SERIES, DELETE_EVENT)
                        .withRecipients(INTERNAL, ALLOWLISTED, NEW_EXTERNAL),
                Rule.of("delete-event", APPROVAL)
                        .withTypes(DELETE_EVENT),
                Rule.of("edit-recurring-series", APPROVAL)
                        .withTypes(EDIT_RECURRING_SERIES),
                Rule.of("event-adult-asked", AUTONOMOUS)
                        .withTypes(CREATE_EVENT, UPDATE_OWN_EVENT).withProvenances(ADULT_INSTRUCTION),
                Rule.of("event-from-content", APPROVAL)
                        .withTypes(CREATE_EVENT, UPDATE_OWN_EVENT).withProvenances(EXTERNAL_CONTENT),

                // A task, list item or routine that came from forwarded mail is planted content
                // until an adult confirms it (ADR 0019). Events from content already need approval.
                Rule.of("task-from-content", APPROVAL)
                        .withTypes(WRITE_TASK, WRITE_SHOPPING_LIST, WRITE_ROUTINE).withProvenances(EXTERNAL_CONTENT),
                Rule.of("tasks-and-lists", AUTONOMOUS)
                        .withTypes(WRITE_TASK, WRITE_SHOPPING_LIST, WRITE_ROUTINE).withRecipients(NONE),
                Rule.of("save-to-drive", AUTONOMOUS)
                        .withTypes(SAVE_TO_DRIVE).withRecipients(NONE),
                Rule.of("profile-change", APPROVAL)
                        .withTypes(UPDATE_PROFILE)));
    }
}
