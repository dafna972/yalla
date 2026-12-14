package yalla.policy;

/** Who would see the action: no one, the two adults, a known contact, or someone new. */
public enum RecipientClass {
    NONE,
    INTERNAL,
    ALLOWLISTED,
    NEW_EXTERNAL
}
