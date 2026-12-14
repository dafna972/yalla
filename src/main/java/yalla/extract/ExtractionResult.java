package yalla.extract;

import java.util.List;

public sealed interface ExtractionResult {

    record Extracted(Extraction extraction) implements ExtractionResult {
    }

    /** The model's output broke the schema. Nothing from it is used. */
    record Rejected(List<String> errors) implements ExtractionResult {
        public Rejected {
            errors = List.copyOf(errors);
        }
    }
}
