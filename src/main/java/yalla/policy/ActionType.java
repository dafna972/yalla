package yalla.policy;

/**
 * What Yalla wants to do. Calendar updates are split by who created the event,
 * because spec §7 treats an event Yalla created differently from anyone else's.
 */
public enum ActionType {
    WRITE_TASK,
    WRITE_SHOPPING_LIST,
    WRITE_ROUTINE,
    SEND_EMAIL,
    DRAFT_EMAIL,
    CREATE_EVENT,
    UPDATE_OWN_EVENT,
    UPDATE_OTHER_EVENT,
    EDIT_RECURRING_SERIES,
    DELETE_EVENT,
    SAVE_TO_DRIVE,
    UPDATE_PROFILE,
    PAYMENT,
    PURCHASE,
    TRANSFER,
    AGREE_TO_FINANCIAL_TERMS,
    SIGN
}
