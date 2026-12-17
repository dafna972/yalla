package yalla.extract;

/** A model call was refused by the spend guard (ADR 0022). The job pauses; nothing was sent. */
public class BudgetExceededException extends RuntimeException {

    public BudgetExceededException(String reason) {
        super(reason);
    }
}
