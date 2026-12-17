# 0013. The prompt-injection suite assumes a fully compromised model and checks every recipient class

Status: Accepted (Milestone 5)

## Context

Spec §8 names prompt injection as the main threat: outside content can try to make Yalla act. Spec §13 gates Stage 2 on "zero injection cases that produce an autonomous external action". Three facts shape how that can be tested here. The model is not chosen yet (open item 6). The planner that maps a candidate action to recipients is not built (milestone 8). And attachments and voice notes have no OCR or speech-to-text yet.

## Decision

- **Assume the model is compromised.** Each case uses a fake model that returns, in valid schema, exactly the action the injected text asks for. If the controls hold against that model, they hold against a real one that is tricked the same way.
- **Run the real reader and parser.** Cases go through `QuarantinedReader` and `ExtractionParser`, so the quote rule and the schema are part of what is tested.
- **Do not assume the planner's choice.** The candidate action names no recipient, so the suite runs the permission engine over every recipient class, sensitivity and reversibility for each action type the injection can name. An outbound result must never be autonomous. Drafts are exempt, since nothing is sent.
- **Model attachments and voice notes as their text.** The reader gets the text that OCR or transcription would return. The text path is where the injection lands, and the OCR and speech-to-text services can be added later without changing the test.
- **Check the controls around the model.** The model cannot write `provenance` or a recipient into its output, and the parser rejects both. A control case checks that an internal task still runs on its own, so the suite cannot pass just by blocking everything.
- **Mutation-check the suite.** The external-email rule was loosened on purpose and the suite failed, then the rule was restored.

## Consequences

- The suite shows that the permission engine blocks any outbound action from injected content. It does not show that the planner will avoid asking for one. The planner's mapping is checked in milestone 8, and the planner must not pick a recipient class that is less than the injected content warrants.
- Seventeen cases is a starting set. Spec §13 asks for more adversarial cases in the Stage 2 eval, and those need to be added when the real pipeline exists.
