package yalla.planner;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import yalla.policy.ActionType;
import yalla.policy.Provenance;
import yalla.policy.ProposedAction;
import yalla.policy.RecipientClass;
import yalla.policy.Reversibility;
import yalla.policy.Sensitivity;

/**
 * The planner (ADR 0018): deterministic code that turns a candidate action's type and provenance into a
 * {@link ProposedAction}. No model is called, and no text from the message is read. Every attribute comes
 * from {@link #TABLE}, which is reviewed like the rules in {@code V1Rules}.
 *
 * <p>Recipient classes follow one rule: a type maps to the widest recipient class its payload can reach.
 * The payloads have no address or attendee field, so only a sent email can reach someone outside the
 * family. Sensitivity is fixed per type, so it is not read from the content yet.
 */
public final class Planner {

    public static final String VERSION = "planner-v1";

    /** One table row. {@code recipients} is null for SEND_EMAIL, which depends on provenance. */
    record Entry(RecipientClass recipients, Sensitivity sensitivity, Reversibility reversibility) {
    }

    static final Map<ActionType, Entry> TABLE = new EnumMap<>(ActionType.class);

    /** Types with no table entry, each with the reason. Financial actions are prohibited (spec §9). */
    static final Map<ActionType, String> UNMAPPED = new EnumMap<>(ActionType.class);

    static {
        put(ActionType.WRITE_TASK, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE);
        put(ActionType.WRITE_SHOPPING_LIST, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE);
        put(ActionType.WRITE_ROUTINE, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE);
        // Sender is an adult's command: the adults only. External content: any recipient is new.
        // The planner never reads an address, so an adult's command is INTERNAL only by provenance (ADR 0018).
        TABLE.put(ActionType.SEND_EMAIL, new Entry(null, Sensitivity.NORMAL, Reversibility.IRREVERSIBLE));
        put(ActionType.DRAFT_EMAIL, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE);
        put(ActionType.CREATE_EVENT, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE);
        put(ActionType.UPDATE_OWN_EVENT, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE_WITH_EFFORT);
        put(ActionType.UPDATE_OTHER_EVENT, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE_WITH_EFFORT);
        put(ActionType.EDIT_RECURRING_SERIES, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE_WITH_EFFORT);
        put(ActionType.DELETE_EVENT, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.IRREVERSIBLE);
        put(ActionType.SAVE_TO_DRIVE, RecipientClass.NONE, Sensitivity.NORMAL, Reversibility.REVERSIBLE);
        // The profile holds children's details, health details and policy numbers (spec §5).
        put(ActionType.UPDATE_PROFILE, RecipientClass.NONE, Sensitivity.SENSITIVE, Reversibility.REVERSIBLE_WITH_EFFORT);

        UNMAPPED.put(ActionType.PAYMENT, "prohibited: Yalla never moves money (spec §9)");
        UNMAPPED.put(ActionType.PURCHASE, "prohibited: Yalla never moves money (spec §9)");
        UNMAPPED.put(ActionType.TRANSFER, "prohibited: Yalla never moves money (spec §9)");
        UNMAPPED.put(ActionType.AGREE_TO_FINANCIAL_TERMS, "prohibited: no financial commitments (spec §9)");
        UNMAPPED.put(ActionType.SIGN, "prohibited: Yalla never signs for an adult (spec §5)");
    }

    private Planner() {
    }

    private static void put(ActionType type, RecipientClass recipients, Sensitivity sensitivity,
                            Reversibility reversibility) {
        TABLE.put(type, new Entry(recipients, sensitivity, reversibility));
    }

    public static Set<ActionType> mapped() {
        return Set.copyOf(TABLE.keySet());
    }

    public static Set<ActionType> unmapped() {
        return Set.copyOf(UNMAPPED.keySet());
    }

    /**
     * Plans one candidate action. The provenance is copied from the extraction, never upgraded: external
     * content stays external whatever the type.
     */
    public static PlanResult plan(ActionType type, Provenance provenance) {
        Entry entry = TABLE.get(type);
        if (entry == null) {
            return new PlanResult.Dropped(type, UNMAPPED.getOrDefault(type, "no table entry"));
        }
        RecipientClass recipients = entry.recipients() != null
                ? entry.recipients()
                : provenance == Provenance.ADULT_INSTRUCTION ? RecipientClass.INTERNAL : RecipientClass.NEW_EXTERNAL;
        return new PlanResult.Planned(new ProposedAction(type, recipients, entry.sensitivity(), provenance,
                entry.reversibility()));
    }
}
