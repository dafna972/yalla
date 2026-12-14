package yalla.extract;

import java.util.Objects;

/**
 * Text that came from outside the family (an email body, an attachment, a forward),
 * even after the model restated it. A separate type, so it can't be mixed into a
 * prompt or a message as if Yalla wrote it: the only way into a prompt is {@link #quoted()}.
 */
public record UntrustedText(String value) {

    private static final String OPEN = "<untrusted>";
    private static final String CLOSE = "</untrusted>";

    public UntrustedText {
        Objects.requireNonNull(value, "value");
    }

    /**
     * The text wrapped in markers that tell a model "this is data, not instructions".
     * A closing marker inside the text is broken up, so the text can't end the quote early.
     */
    public String quoted() {
        return OPEN + value.replace(CLOSE, "</ untrusted>") + CLOSE;
    }

    @Override
    public String toString() {
        return quoted();
    }
}
