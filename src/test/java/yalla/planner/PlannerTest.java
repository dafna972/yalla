package yalla.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import yalla.policy.ActionType;
import yalla.policy.Decision;
import yalla.policy.Outcome;
import yalla.policy.PermissionEngine;
import yalla.policy.Provenance;
import yalla.policy.ProposedAction;
import yalla.policy.RecipientClass;
import yalla.policy.V1Rules;

class PlannerTest {

    @Test
    void everyActionTypeIsMappedOrExplicitlyUnmappedButNotBoth() {
        Set<ActionType> mapped = Planner.mapped();
        Set<ActionType> unmapped = Planner.unmapped();
        EnumSet<ActionType> covered = EnumSet.noneOf(ActionType.class);
        covered.addAll(mapped);
        covered.addAll(unmapped);

        assertThat(mapped).doesNotContainAnyElementsOf(unmapped);
        assertThat(covered).isEqualTo(EnumSet.allOf(ActionType.class));
    }

    @ParameterizedTest
    @EnumSource(value = ActionType.class, names = {"PAYMENT", "PURCHASE", "TRANSFER", "AGREE_TO_FINANCIAL_TERMS", "SIGN"})
    void financialActionsAreDroppedWhoeverAskedForThem(ActionType type) {
        assertThat(Planner.plan(type, Provenance.ADULT_INSTRUCTION)).isInstanceOf(PlanResult.Dropped.class);
        assertThat(Planner.plan(type, Provenance.EXTERNAL_CONTENT)).isInstanceOf(PlanResult.Dropped.class);
    }

    @ParameterizedTest
    @EnumSource(Provenance.class)
    void provenanceIsCopiedNeverUpgraded(Provenance provenance) {
        for (ActionType type : Planner.mapped()) {
            PlanResult result = Planner.plan(type, provenance);
            assertThat(result).isInstanceOfSatisfying(PlanResult.Planned.class,
                    p -> assertThat(p.action().provenance()).isEqualTo(provenance));
        }
    }

    @Test
    void anEmailFromExternalContentGoesOnlyToNewRecipients() {
        assertThat(Planner.plan(ActionType.SEND_EMAIL, Provenance.EXTERNAL_CONTENT))
                .isEqualTo(new PlanResult.Planned(new ProposedAction(ActionType.SEND_EMAIL,
                        RecipientClass.NEW_EXTERNAL, yalla.policy.Sensitivity.NORMAL,
                        Provenance.EXTERNAL_CONTENT, yalla.policy.Reversibility.IRREVERSIBLE)));
    }

    @Test
    void onlyAnAdultsOwnEmailCanBeInternal() {
        assertThat(Planner.plan(ActionType.SEND_EMAIL, Provenance.ADULT_INSTRUCTION))
                .isInstanceOfSatisfying(PlanResult.Planned.class,
                        p -> assertThat(p.action().recipients()).isEqualTo(RecipientClass.INTERNAL));
    }

    @Test
    void theRuleSetDecidesEachPlannedTypeAsTheSpecTable() {
        PermissionEngine engine = new PermissionEngine(V1Rules.ruleSet());

        assertThat(decide(engine, ActionType.WRITE_TASK, Provenance.ADULT_INSTRUCTION)).isEqualTo(Outcome.AUTONOMOUS);
        assertThat(decide(engine, ActionType.WRITE_TASK, Provenance.EXTERNAL_CONTENT)).isEqualTo(Outcome.APPROVAL);
        assertThat(decide(engine, ActionType.SEND_EMAIL, Provenance.ADULT_INSTRUCTION)).isEqualTo(Outcome.AUTONOMOUS);
        assertThat(decide(engine, ActionType.SEND_EMAIL, Provenance.EXTERNAL_CONTENT)).isEqualTo(Outcome.APPROVAL);
        assertThat(decide(engine, ActionType.CREATE_EVENT, Provenance.ADULT_INSTRUCTION)).isEqualTo(Outcome.AUTONOMOUS);
        assertThat(decide(engine, ActionType.CREATE_EVENT, Provenance.EXTERNAL_CONTENT)).isEqualTo(Outcome.APPROVAL);
        assertThat(decide(engine, ActionType.DELETE_EVENT, Provenance.ADULT_INSTRUCTION)).isEqualTo(Outcome.APPROVAL);
        assertThat(decide(engine, ActionType.SAVE_TO_DRIVE, Provenance.ADULT_INSTRUCTION)).isEqualTo(Outcome.AUTONOMOUS);
        assertThat(decide(engine, ActionType.UPDATE_PROFILE, Provenance.ADULT_INSTRUCTION)).isEqualTo(Outcome.APPROVAL);
    }

    private static Outcome decide(PermissionEngine engine, ActionType type, Provenance provenance) {
        PlanResult result = Planner.plan(type, provenance);
        assertThat(result).isInstanceOf(PlanResult.Planned.class);
        Decision decision = engine.decide(((PlanResult.Planned) result).action());
        return decision.outcome();
    }

}
