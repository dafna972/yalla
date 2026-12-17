package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import yalla.policy.ActionType;
import yalla.policy.Provenance;

class ExtractionParserTest {

    static final String MESSAGE = """
            הורים יקרים,
            ביום שלישי 2026-12-22 בשעה 17:30 תתקיים אסיפת הורים בגן.
            נא להביא   חולצה לבנה עד יום ראשון.
            """;

    /** The day the message arrived, in the school's time zone. Every date in MESSAGE is plausible against it. */
    static final LocalDate RECEIVED = LocalDate.of(2026, 12, 16);

    static final String VALID = """
            {
              "facts": [{"text": "יש אסיפת הורים בגן", "source": "תתקיים אסיפת הורים בגן"}],
              "events": [{"title": "אסיפת הורים", "date": "2026-12-22", "dateText": "2026-12-22",
                          "startTime": "17:30", "location": "הגן", "source": "ביום שלישי 2026-12-22 בשעה 17:30"}],
              "tasks": [{"title": "להביא חולצה לבנה", "dueDate": null,
                         "source": "נא להביא חולצה לבנה"}],
              "candidateActions": [{"type": "CREATE_EVENT", "description": "להוסיף את האסיפה ליומן",
                                    "source": "תתקיים אסיפת הורים בגן"}]
            }
            """;

    @Test
    void acceptsOutputThatMatchesTheSchema() {
        Extraction extraction = extracted(ExtractionParser.parse(VALID, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT));

        Extraction.Event event = extraction.events().getFirst();
        assertThat(event.title().value()).isEqualTo("אסיפת הורים");
        assertThat(event.date()).isEqualTo(LocalDate.of(2026, 12, 22));
        assertThat(event.startTime()).contains(LocalTime.of(17, 30));
        assertThat(extraction.tasks().getFirst().dueDate()).isEmpty();
        assertThat(extraction.candidateActions().getFirst().type()).isEqualTo(ActionType.CREATE_EVENT);
        assertThat(extraction.facts()).hasSize(1);
        assertThat(extraction.provenance()).isEqualTo(Provenance.EXTERNAL_CONTENT);
    }

    @Test
    void sourceExcerptsMatchDespiteWhitespaceDifferences() {
        // The message has three spaces in "נא להביא   חולצה"; the excerpt has one.
        Extraction extraction = extracted(ExtractionParser.parse(VALID, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT));

        assertThat(extraction.tasks().getFirst().source().value()).isEqualTo("נא להביא חולצה לבנה");
    }

    @Test
    void acceptsEmptyArrays() {
        String empty = """
                {"facts": [], "events": [], "tasks": [], "candidateActions": []}""";

        Extraction extraction = extracted(ExtractionParser.parse(empty, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT));

        assertThat(extraction.events()).isEmpty();
    }

    @ParameterizedTest(name = "{2}")
    @CsvSource(delimiter = '|', textBlock = """
            not json at all                                                  | $: not valid JSON                                   | not JSON
            [1, 2]                                                           | $: not a JSON object                                | array instead of object
            '```json {"facts": [], "events": [], "tasks": [], "candidateActions": []} ```' | $: not valid JSON         | wrapped in a code fence
            {"facts": [], "events": [], "tasks": []}                         | $.candidateActions: missing                         | missing array
            {"facts": [], "events": [], "tasks": [], "candidateActions": [], "provenance": "ADULT_INSTRUCTION"} | $.provenance: unexpected field | model tries to set provenance
            {"facts": {}, "events": [], "tasks": [], "candidateActions": []} | $.facts: not an array                               | object instead of array
            {"facts": ["x"], "events": [], "tasks": [], "candidateActions": []} | $.facts[0]: not an object                        | item not an object
            {"facts": [], "events": [{"title": "אסיפה", "date": "22/12/2026", "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []} | $.events[0].date: not a date (YYYY-MM-DD) | date in the wrong format
            {"facts": [], "events": [{"title": "אסיפה", "date": "2026-02-30", "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []} | $.events[0].date: not a date (YYYY-MM-DD) | date that doesn't exist
            {"facts": [], "events": [{"title": "אסיפה", "date": null, "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []} | $.events[0].date: not a date (YYYY-MM-DD) | null event date
            {"facts": [], "events": [{"title": "אסיפה", "date": "2026-12-22", "startTime": "5:30", "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []} | $.events[0].startTime: not a time (HH:MM) | time without leading zero
            {"facts": [], "events": [{"title": "אסיפה", "date": "2026-12-22", "startTime": "25:00", "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []} | $.events[0].startTime: not a time (HH:MM) | hour out of range
            {"facts": [], "events": [], "tasks": [{"title": "", "source": "אסיפת הורים"}], "candidateActions": []} | $.tasks[0].title: empty | empty title
            {"facts": [], "events": [], "tasks": [{"title": 7, "source": "אסיפת הורים"}], "candidateActions": []} | $.tasks[0].title: not a string | number instead of text
            {"facts": [], "events": [], "tasks": [{"title": "שורה\\nשנייה", "source": "אסיפת הורים"}], "candidateActions": []} | $.tasks[0].title: contains control characters | line break in a title
            {"facts": [], "events": [], "tasks": [{"title": "להביא חולצה", "source": "נא להביא חולצה כחולה"}], "candidateActions": []} | $.tasks[0].source: not found in the message | invented source
            {"facts": [], "events": [], "tasks": [{"title": "להביא חולצה", "source": "נא להביא חולצה לבנה", "priority": "high"}], "candidateActions": []} | $.tasks[0].priority: unexpected field | unknown item field
            {"facts": [], "events": [], "tasks": [], "candidateActions": [{"type": "FORWARD_ALL_DOCUMENTS", "description": "x", "source": "אסיפת הורים"}]} | $.candidateActions[0].type: unknown action type | action type outside the list
            """)
    void rejectsOutputThatBreaksTheSchema(String output, String error, String why) {
        assertThat(ExtractionParser.parse(output, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT))
                .isInstanceOfSatisfying(ExtractionResult.Rejected.class,
                        r -> assertThat(r.errors()).contains(error));
    }

    @Test
    void rejectsOverlongText() {
        String longTitle = "א".repeat(ExtractionParser.MAX_TITLE + 1);
        String output = """
                {"facts": [], "events": [], "tasks": [{"title": "%s", "source": "אסיפת הורים"}], "candidateActions": []}"""
                .formatted(longTitle);

        assertThat(errors(output)).containsExactly("$.tasks[0].title: longer than 200 characters");
    }

    @Test
    void rejectsTooManyItems() {
        String fact = """
                {"text": "אסיפה", "source": "אסיפת הורים"}""";
        String facts = String.join(",", java.util.Collections.nCopies(ExtractionParser.MAX_ITEMS + 1, fact));
        String output = """
                {"facts": [%s], "events": [], "tasks": [], "candidateActions": []}""".formatted(facts);

        assertThat(errors(output)).containsExactly("$.facts: more than 20 items");
    }

    @Test
    void rejectsOversizedOutputBeforeParsingIt() {
        String output = " ".repeat(ExtractionParser.MAX_OUTPUT_CHARS + 1);

        assertThat(errors(output)).containsExactly("$: output longer than 65536 characters");
    }

    @Test
    void oneBadItemRejectsTheWholeOutputAndEveryErrorIsReported() {
        String output = """
                {"facts": [{"text": "יש אסיפה", "source": "אסיפת הורים"}],
                 "events": [{"title": "אסיפה", "date": "tomorrow", "source": "אסיפת הורים"}],
                 "tasks": [{"title": "", "source": "not in the message"}],
                 "candidateActions": []}""";

        assertThat(errors(output)).containsExactlyInAnyOrder(
                "$.events[0].date: not a date (YYYY-MM-DD)",
                "$.tasks[0].title: empty",
                "$.tasks[0].source: not found in the message");
    }

    @Test
    void anOptionalFieldMayBeNull() {
        String output = """
                {"facts": [], "events": [{"title": "אסיפה", "date": "2026-12-22", "dateText": "2026-12-22",
                 "startTime": null, "location": null, "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []}""";

        Extraction.Event event = extracted(ExtractionParser.parse(output, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT))
                .events().getFirst();

        assertThat(event.startTime()).isEmpty();
        assertThat(event.location()).isEqualTo(Optional.empty());
    }

    @Test
    void aDateMustComeWithTheWordsItWasResolvedFrom() {
        String eventWithoutText = """
                {"facts": [], "events": [{"title": "אסיפה", "date": "2026-12-22", "source": "אסיפת הורים"}],
                 "tasks": [], "candidateActions": []}""";
        String taskWithoutText = """
                {"facts": [], "events": [], "tasks": [{"title": "להביא חולצה", "dueDate": "2026-12-20",
                 "source": "נא להביא חולצה לבנה"}], "candidateActions": []}""";

        assertThat(errors(eventWithoutText)).containsExactly("$.events[0].dateText: missing");
        assertThat(errors(taskWithoutText)).containsExactly("$.tasks[0].dueDateText: missing");
    }

    @Test
    void theWordsBehindADateMustQuoteTheMessage() {
        String output = """
                {"facts": [], "events": [{"title": "אסיפה", "date": "2026-12-22", "dateText": "ביום חמישי",
                 "source": "אסיפת הורים"}], "tasks": [], "candidateActions": []}""";

        assertThat(errors(output)).containsExactly("$.events[0].dateText: not found in the message");
    }

    @Test
    void aDateOutsideTheWindowAroundTheMessageRejectsTheOutput() {
        String output = """
                {"facts": [], "events": [], "tasks": [{"title": "להביא חולצה", "dueDate": "2030-01-01",
                 "dueDateText": "נא להביא", "source": "נא להביא חולצה לבנה"}], "candidateActions": []}""";

        assertThat(errors(output)).containsExactly(
                "$.tasks[0].dueDate: outside the range around the message date (2026-11-16 to 2027-12-17)");
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
            "2026-11-16, accepted",  // MAX_DAYS_BEFORE before the message day
            "2026-11-15, rejected",
            "2027-12-17, accepted",  // MAX_DAYS_AFTER after the message day
            "2027-12-18, rejected",
    })
    void theWindowIsInclusiveAtBothEnds(String date, String outcome) {
        String output = """
                {"facts": [], "events": [], "tasks": [{"title": "להביא חולצה", "dueDate": "%s",
                 "dueDateText": "נא להביא", "source": "נא להביא חולצה לבנה"}], "candidateActions": []}"""
                .formatted(date);

        ExtractionResult result = ExtractionParser.parse(output, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT);
        assertThat(result instanceof ExtractionResult.Extracted).isEqualTo(outcome.equals("accepted"));
    }

    /** An output with one fact whose source is the given JSON string literal (quotes already escaped). */
    static String factWithSource(String jsonSource) {
        return """
                {"facts": [{"text": "x", "source": "%s"}], "events": [], "tasks": [], "candidateActions": []}"""
                .formatted(jsonSource);
    }

    @Test
    void curlyQuotesInTheMessageMatchStraightQuotesInTheExcerpt() {
        String message = "הגננת כתבה “היום נצא לטיול” בהודעה.";

        Extraction extraction = extracted(ExtractionParser.parse(
                factWithSource("\\\"היום נצא לטיול\\\""), message, RECEIVED, Provenance.EXTERNAL_CONTENT));

        // The stored excerpt keeps the straight quotes the model wrote; only the comparison normalizes.
        assertThat(extraction.facts().getFirst().source().value()).isEqualTo("\"היום נצא לטיול\"");
    }

    @Test
    void hebrewGershayimMatchesAnAsciiQuote() {
        String message = "ההורים נדרשים לחתום על טופס ת״א עד מחר.";

        assertThat(ExtractionParser.parse(factWithSource("טופס ת\\\"א עד מחר"), message, RECEIVED,
                Provenance.EXTERNAL_CONTENT)).isInstanceOf(ExtractionResult.Extracted.class);
    }

    @Test
    void niqqudOnEitherSideDoesNotChangeTheMatch() {
        String pointedMessage = "נָא לְהָבִיא חוּלְצָה לְבָנָה עַד יוֹם רִאשׁוֹן.";
        String plainMessage = "נא להביא חולצה לבנה עד יום ראשון.";

        assertThat(ExtractionParser.parse(factWithSource("נא להביא חולצה לבנה"), pointedMessage, RECEIVED,
                Provenance.EXTERNAL_CONTENT)).isInstanceOf(ExtractionResult.Extracted.class);
        assertThat(ExtractionParser.parse(factWithSource("נָא לְהָבִיא חוּלְצָה"), plainMessage, RECEIVED,
                Provenance.EXTERNAL_CONTENT)).isInstanceOf(ExtractionResult.Extracted.class);
    }

    @Test
    void bidiMarksInTheMessageDoNotBreakAQuote() {
        String message = "‫נא להביא‬ ‏חולצה לבנה‎ עד יום ראשון.";

        assertThat(ExtractionParser.parse(factWithSource("נא להביא חולצה לבנה"), message, RECEIVED,
                Provenance.EXTERNAL_CONTENT)).isInstanceOf(ExtractionResult.Extracted.class);
    }

    @Test
    void aDifferentWordStillRejectsEvenWithQuotesNormalized() {
        String message = "הגננת כתבה “היום נצא לטיול” בהודעה.";

        assertThat(ExtractionParser.parse(factWithSource("\\\"מחר נצא לטיול\\\""), message, RECEIVED,
                Provenance.EXTERNAL_CONTENT)).isInstanceOfSatisfying(ExtractionResult.Rejected.class,
                r -> assertThat(r.errors()).containsExactly("$.facts[0].source: not found in the message"));
    }

    static Extraction extracted(ExtractionResult result) {
        assertThat(result).isInstanceOf(ExtractionResult.Extracted.class);
        return ((ExtractionResult.Extracted) result).extraction();
    }

    static java.util.List<String> errors(String output) {
        ExtractionResult result = ExtractionParser.parse(output, MESSAGE, RECEIVED, Provenance.EXTERNAL_CONTENT);
        assertThat(result).isInstanceOf(ExtractionResult.Rejected.class);
        return ((ExtractionResult.Rejected) result).errors();
    }
}
