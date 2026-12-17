package yalla.extract;

/** Where the reader sends each model call's lineage. The default discards it. */
public interface LlmCallSink {

    LlmCallSink NONE = call -> {
    };

    void record(LlmCall call);
}
