package yalla.policy;

import java.util.Objects;

/** An action described by the five attributes the rules match on (spec §7). */
public record ProposedAction(
        ActionType type,
        RecipientClass recipients,
        Sensitivity sensitivity,
        Provenance provenance,
        Reversibility reversibility) {

    public ProposedAction {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(recipients, "recipients");
        Objects.requireNonNull(sensitivity, "sensitivity");
        Objects.requireNonNull(provenance, "provenance");
        Objects.requireNonNull(reversibility, "reversibility");
        if (type == ActionType.SEND_EMAIL && recipients == RecipientClass.NONE) {
            throw new IllegalArgumentException("an email needs recipients");
        }
    }
}
