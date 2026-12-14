package yalla.policy;

/**
 * Where the action came from. An adult's own instruction is trusted; anything derived
 * from email, attachments or forwarded messages was written by someone else.
 */
public enum Provenance {
    ADULT_INSTRUCTION,
    EXTERNAL_CONTENT
}
