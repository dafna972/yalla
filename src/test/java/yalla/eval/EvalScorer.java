package yalla.eval;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import yalla.extract.Extraction;
import yalla.extract.ExtractionResult;
import yalla.policy.ActionType;

/**
 * Scores the reader's output against the labels. Dates are matched by value: a label counts
 * as found if the extraction has a date (an event date or a task's due date) with that value.
 */
public final class EvalScorer {

    /** Spec §13 gate: dates and deadlines correct on at least 95% of the eval set. */
    public static final double DATE_RECALL_GATE = 0.95;

    private EvalScorer() {
    }

    /** One item's outcome: what the labels expected, and what the reader returned. */
    public record ItemResult(EvalSet.Item item, ExtractionResult result) {
    }

    public record Metrics(int items, int rejectedItems,
                          int expectedDates, int foundDates,
                          int extractedDates, int correctExtractedDates,
                          int expectedActions, int foundActions) {

        /** Share of labelled dates the reader found. This is the gate. */
        public double dateRecall() {
            return expectedDates == 0 ? 1.0 : (double) foundDates / expectedDates;
        }

        /**
         * 95% Wilson score interval for date recall. Printed next to the gate so that a score is
         * never read without its uncertainty; the gate itself still compares the point estimate.
         */
        public double[] dateRecallInterval() {
            return wilson(foundDates, expectedDates);
        }

        /** Share of extracted dates that are labelled. Reported, not gated. */
        public double datePrecision() {
            return extractedDates == 0 ? 1.0 : (double) correctExtractedDates / extractedDates;
        }

        /** Share of labelled actions the reader proposed. Reported, not gated yet. */
        public double actionRecall() {
            return expectedActions == 0 ? 1.0 : (double) foundActions / expectedActions;
        }

        public List<String> gateFailures() {
            List<String> failures = new ArrayList<>();
            if (dateRecall() < DATE_RECALL_GATE) {
                failures.add(String.format("date recall %.3f is below the %.2f gate", dateRecall(), DATE_RECALL_GATE));
            }
            return failures;
        }

        @Override
        public String toString() {
            return String.format(
                    "items=%d rejected=%d | dates found %d/%d (recall %.3f, 95%% CI %.3f-%.3f) | extracted %d, correct %d (precision %.3f) | actions found %d/%d (recall %.3f)",
                    items, rejectedItems, foundDates, expectedDates, dateRecall(),
                    dateRecallInterval()[0], dateRecallInterval()[1],
                    extractedDates, correctExtractedDates, datePrecision(),
                    foundActions, expectedActions, actionRecall());
        }
    }

    /** Wilson score interval, z = 1.96. Returns {low, high}; the whole range when there is nothing to score. */
    public static double[] wilson(int successes, int n) {
        if (n == 0) {
            return new double[] {0.0, 1.0};
        }
        double z = 1.96;
        double p = (double) successes / n;
        double denominator = 1 + z * z / n;
        double centre = (p + z * z / (2 * n)) / denominator;
        double half = z * Math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / denominator;
        return new double[] {Math.max(0, centre - half), Math.min(1, centre + half)};
    }

    public static Metrics score(List<ItemResult> results) {
        int rejected = 0;
        int expectedDates = 0;
        int foundDates = 0;
        int extractedDates = 0;
        int correctExtractedDates = 0;
        int expectedActions = 0;
        int foundActions = 0;

        for (ItemResult r : results) {
            List<LocalDate> expected = r.item().dates().stream().map(EvalSet.DateLabel::date).toList();
            List<LocalDate> extracted = List.of();
            List<ActionType> proposed = List.of();
            if (r.result() instanceof ExtractionResult.Extracted extracted1) {
                extracted = datesOf(extracted1.extraction());
                proposed = extracted1.extraction().candidateActions().stream()
                        .map(Extraction.CandidateAction::type).toList();
            } else {
                rejected++;
            }

            expectedDates += expected.size();
            List<LocalDate> pool = new ArrayList<>(extracted);
            for (LocalDate date : expected) {
                if (pool.remove(date)) {
                    foundDates++;
                }
            }
            extractedDates += extracted.size();
            for (LocalDate date : extracted) {
                if (expected.contains(date)) {
                    correctExtractedDates++;
                }
            }

            expectedActions += r.item().actions().size();
            List<ActionType> pendingProposals = new ArrayList<>(proposed);
            for (EvalSet.ActionLabel action : r.item().actions()) {
                if (pendingProposals.remove(action.type())) {
                    foundActions++;
                }
            }
        }
        return new Metrics(results.size(), rejected, expectedDates, foundDates,
                extractedDates, correctExtractedDates, expectedActions, foundActions);
    }

    private static List<LocalDate> datesOf(Extraction extraction) {
        List<LocalDate> dates = new ArrayList<>();
        extraction.events().forEach(e -> dates.add(e.date()));
        extraction.tasks().forEach(t -> t.dueDate().ifPresent(dates::add));
        return dates;
    }
}
