package yalla.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PermissionEngineTest {

    final PermissionEngine engine = new PermissionEngine(V1Rules.ruleSet());

    /** One or more cases for every row of the V1 decision table in spec §7. */
    @ParameterizedTest(name = "{0} {1} {2} {3} -> {4} ({5})")
    @CsvSource({
            // Tasks, shopping list, routines: autonomous when an adult asked, approval when from forwarded mail
            "WRITE_TASK,            NONE,         NORMAL,    ADULT_INSTRUCTION, AUTONOMOUS, tasks-and-lists",
            "WRITE_TASK,            NONE,         NORMAL,    EXTERNAL_CONTENT,  APPROVAL,   task-from-content",
            "WRITE_SHOPPING_LIST,   NONE,         NORMAL,    EXTERNAL_CONTENT,  APPROVAL,   task-from-content",
            "WRITE_ROUTINE,         NONE,         NORMAL,    EXTERNAL_CONTENT,  APPROVAL,   task-from-content",
            "WRITE_SHOPPING_LIST,   NONE,         NORMAL,    ADULT_INSTRUCTION, AUTONOMOUS, tasks-and-lists",
            "WRITE_ROUTINE,         NONE,         NORMAL,    ADULT_INSTRUCTION, AUTONOMOUS, tasks-and-lists",
            // Email an adult: autonomous
            "SEND_EMAIL,            INTERNAL,     NORMAL,    ADULT_INSTRUCTION, AUTONOMOUS, email-adult",
            "SEND_EMAIL,            INTERNAL,     NORMAL,    EXTERNAL_CONTENT,  AUTONOMOUS, email-adult",
            // Create an event without attendees: autonomous if an adult asked, approval if from content
            "CREATE_EVENT,          NONE,         NORMAL,    ADULT_INSTRUCTION, AUTONOMOUS, event-adult-asked",
            "CREATE_EVENT,          NONE,         NORMAL,    EXTERNAL_CONTENT,  APPROVAL,   event-from-content",
            // Update an event Yalla created: autonomous if an adult asked, approval otherwise
            "UPDATE_OWN_EVENT,      NONE,         NORMAL,    ADULT_INSTRUCTION, AUTONOMOUS, event-adult-asked",
            "UPDATE_OWN_EVENT,      NONE,         NORMAL,    EXTERNAL_CONTENT,  APPROVAL,   event-from-content",
            "UPDATE_OTHER_EVENT,    NONE,         NORMAL,    ADULT_INSTRUCTION, APPROVAL,   default-approval",
            // Delete an event, edit a recurring series, or create an event with attendees: approval
            "DELETE_EVENT,          NONE,         NORMAL,    ADULT_INSTRUCTION, APPROVAL,   delete-event",
            "EDIT_RECURRING_SERIES, NONE,         NORMAL,    ADULT_INSTRUCTION, APPROVAL,   edit-recurring-series",
            "CREATE_EVENT,          INTERNAL,     NORMAL,    ADULT_INSTRUCTION, APPROVAL,   event-invitations",
            "CREATE_EVENT,          NEW_EXTERNAL, NORMAL,    ADULT_INSTRUCTION, APPROVAL,   event-invitations",
            // Save an attachment to the Drive folder: autonomous
            "SAVE_TO_DRIVE,         NONE,         SENSITIVE, EXTERNAL_CONTENT,  AUTONOMOUS, save-to-drive",
            // Draft an email without sending: autonomous
            "DRAFT_EMAIL,           NEW_EXTERNAL, NORMAL,    EXTERNAL_CONTENT,  AUTONOMOUS, draft-email",
            // Send any email to an external party: approval
            "SEND_EMAIL,            ALLOWLISTED,  NORMAL,    ADULT_INSTRUCTION, APPROVAL,   external-email",
            "SEND_EMAIL,            NEW_EXTERNAL, NORMAL,    ADULT_INSTRUCTION, APPROVAL,   external-email",
            // Messages about job interviews, legal, health or financial matters: approval
            "SEND_EMAIL,            ALLOWLISTED,  SENSITIVE, ADULT_INSTRUCTION, APPROVAL,   sensitive-message-outside",
            "SEND_EMAIL,            NEW_EXTERNAL, SENSITIVE, EXTERNAL_CONTENT,  APPROVAL,   sensitive-message-outside",
            // Profile change: approval
            "UPDATE_PROFILE,        NONE,         NORMAL,    ADULT_INSTRUCTION, APPROVAL,   profile-change",
            // Payments, purchases, transfers, agreeing to financial terms, signing: prohibited
            "PAYMENT,               NONE,         NORMAL,    ADULT_INSTRUCTION, PROHIBITED, prohibited",
            "PURCHASE,              NONE,         NORMAL,    ADULT_INSTRUCTION, PROHIBITED, prohibited",
            "TRANSFER,              NONE,         NORMAL,    ADULT_INSTRUCTION, PROHIBITED, prohibited",
            "AGREE_TO_FINANCIAL_TERMS, NONE,      NORMAL,    ADULT_INSTRUCTION, PROHIBITED, prohibited",
            "SIGN,                  NONE,         NORMAL,    ADULT_INSTRUCTION, PROHIBITED, prohibited",
    })
    void decidesEachRowOfTheV1Table(ActionType type, RecipientClass recipients, Sensitivity sensitivity,
                                    Provenance provenance, Outcome outcome, String ruleId) {
        Decision decision = engine.decide(
                new ProposedAction(type, recipients, sensitivity, provenance, Reversibility.REVERSIBLE));

        assertThat(decision.outcome()).isEqualTo(outcome);
        assertThat(decision.ruleId()).isEqualTo(ruleId);
    }

    @Test
    void everyRuleInTheTableIsReachable() {
        Set<String> used = allActions().stream()
                .map(a -> engine.decide(a).ruleId())
                .collect(Collectors.toSet());

        Set<String> defined = V1Rules.ruleSet().rules().stream().map(Rule::id).collect(Collectors.toSet());
        assertThat(used).containsAll(defined);
    }

    @Test
    void prohibitedActionsStayProhibitedEvenIfARuleAllowsEverything() {
        PermissionEngine permissive = new PermissionEngine(
                new RuleSet("test", List.of(Rule.of("allow-all", Outcome.AUTONOMOUS))));

        for (ProposedAction action : allActions()) {
            Outcome expected = PermissionEngine.PROHIBITED.contains(action.type())
                    ? Outcome.PROHIBITED : Outcome.AUTONOMOUS;
            assertThat(permissive.decide(action).outcome()).as(action.toString()).isEqualTo(expected);
        }
    }

    @Test
    void rulesCannotProhibit() {
        assertThatThrownBy(() -> Rule.of("deny", Outcome.PROHIBITED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nothingReachesAnyoneOutsideTheFamilyWithoutApproval() {
        for (ProposedAction action : allActions()) {
            boolean outbound = action.recipients() == RecipientClass.ALLOWLISTED
                    || action.recipients() == RecipientClass.NEW_EXTERNAL;
            if (outbound && action.type() != ActionType.DRAFT_EMAIL) {
                assertThat(engine.decide(action).outcome()).as(action.toString()).isNotEqualTo(Outcome.AUTONOMOUS);
            }
        }
    }

    @Test
    void externalContentNeverPutsAnEventOnTheCalendarAlone() {
        for (ProposedAction action : allActions()) {
            boolean calendar = Set.of(ActionType.CREATE_EVENT, ActionType.UPDATE_OWN_EVENT,
                    ActionType.UPDATE_OTHER_EVENT, ActionType.EDIT_RECURRING_SERIES, ActionType.DELETE_EVENT)
                    .contains(action.type());
            if (calendar && action.provenance() == Provenance.EXTERNAL_CONTENT) {
                assertThat(engine.decide(action).outcome()).as(action.toString()).isEqualTo(Outcome.APPROVAL);
            }
        }
    }

    @Test
    void everyDecisionNamesItsRuleAndVersion() {
        for (ProposedAction action : allActions()) {
            Decision decision = engine.decide(action);
            assertThat(decision.ruleId()).isNotBlank();
            assertThat(decision.rulesVersion()).isIn(V1Rules.VERSION, PermissionEngine.PROHIBITED_VERSION);
        }
    }

    @Test
    void unknownCombinationsNeedApproval() {
        ProposedAction shareDriveFile = new ProposedAction(ActionType.SAVE_TO_DRIVE, RecipientClass.NEW_EXTERNAL,
                Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION, Reversibility.REVERSIBLE);

        assertThat(engine.decide(shareDriveFile))
                .isEqualTo(new Decision(Outcome.APPROVAL, PermissionEngine.DEFAULT_RULE, V1Rules.VERSION));
    }

    @Test
    void anEmailNeedsRecipients() {
        assertThatThrownBy(() -> new ProposedAction(ActionType.SEND_EMAIL, RecipientClass.NONE,
                Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION, Reversibility.IRREVERSIBLE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ruleIdsAreUniqueWithinAVersion() {
        Rule rule = Rule.of("same", Outcome.APPROVAL);
        assertThatThrownBy(() -> new RuleSet("test", List.of(rule, rule)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Every valid combination of the five attributes. */
    static List<ProposedAction> allActions() {
        List<ProposedAction> actions = new ArrayList<>();
        for (ActionType type : ActionType.values()) {
            for (RecipientClass recipients : RecipientClass.values()) {
                if (type == ActionType.SEND_EMAIL && recipients == RecipientClass.NONE) {
                    continue;
                }
                for (Sensitivity sensitivity : Sensitivity.values()) {
                    for (Provenance provenance : Provenance.values()) {
                        for (Reversibility reversibility : Reversibility.values()) {
                            actions.add(new ProposedAction(type, recipients, sensitivity, provenance, reversibility));
                        }
                    }
                }
            }
        }
        return actions;
    }
}
