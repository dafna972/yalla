package yalla.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class EvalScorerTest {

    /** 38 of 40 is the case the review used: the interval is wide enough to hide a mediocre model. */
    @Test
    void theWilsonIntervalShowsHowMuchTheScoreCanMove() {
        double[] interval = EvalScorer.wilson(38, 40);

        assertThat(interval[0]).isCloseTo(0.835, within(0.002));
        assertThat(interval[1]).isCloseTo(0.986, within(0.002));
    }

    @Test
    void aPerfectScoreOnAHundredItemsStillHasAVisibleLowerBound() {
        double[] interval = EvalScorer.wilson(100, 100);

        assertThat(interval[0]).isCloseTo(0.963, within(0.002));
        assertThat(interval[1]).isCloseTo(1.0, within(1e-9));
    }

    @Test
    void withNothingToScoreTheIntervalIsTheWholeRange() {
        assertThat(EvalScorer.wilson(0, 0)).containsExactly(0.0, 1.0);
    }
}
