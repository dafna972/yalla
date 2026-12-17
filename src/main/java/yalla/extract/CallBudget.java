package yalla.extract;

/** Checked before every model call. Throws {@link BudgetExceededException} to stop the call. */
public interface CallBudget {

    CallBudget UNLIMITED = inputChars -> {
    };

    void beforeCall(int inputChars);
}
