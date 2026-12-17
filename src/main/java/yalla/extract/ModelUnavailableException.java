package yalla.extract;

/** The model was not called, because the circuit breaker is open (ADR 0022). Nothing was sent. */
public class ModelUnavailableException extends RuntimeException {

    public ModelUnavailableException(String message) {
        super(message);
    }
}
