package com.lifeindex;

import java.math.BigDecimal;
import com.lifeindex.engine.Scoring;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScoringTest {
    private final BigDecimal start = new BigDecimal("100.00");

    @Test void completedGoalInOfflineMode() {
        assertEquals(new BigDecimal("101.00"), Scoring.calculate(start, 0, false, true, List.of(100), List.of()).next());
    }
    @Test void adaptiveBaselineRewardsImprovement() {
        var score = Scoring.calculate(start, 2, false, false, List.of(100), List.of(0, 0));
        assertEquals(0.5, score.adjustment());
        assertEquals(new BigDecimal("102.50"), score.next());
    }
    @Test void intentionalRestWithoutGoalsIsNeutral() {
        assertEquals(start, Scoring.calculate(start, 0, true, false, List.of(), List.of(2)).next());
    }
    @Test void restFlagDoesNotHideReportedSetback() {
        assertEquals(new BigDecimal("99.00"), Scoring.calculate(start, -2, true, false, List.of(), List.of(2)).next());
    }
    @Test void committedGoalsStillCountOnRestDays() {
        assertEquals(new BigDecimal("99.00"), Scoring.calculate(start, 0, true, false, List.of(0, 0, 0), List.of(2)).next());
    }
    @Test void noGoalsAndAmbiguousTextAreNeutral() {
        assertEquals(start, Scoring.calculate(start, 0, false, true, List.of(), List.of(2)).next());
    }
    @Test void substantialPartialGoalIsRewarded() {
        assertEquals(new BigDecimal("101.60"), Scoring.calculate(start, 2, false, false, List.of(80), List.of()).next());
        assertEquals(new BigDecimal("101.10"), Scoring.calculate(start, 1, false, false, List.of(80), List.of()).next());
        assertEquals(new BigDecimal("100.60"), Scoring.calculate(start, 0, false, true, List.of(80), List.of()).next());
    }
    @Test void goalProgressIsAveragedAndBounded() {
        assertEquals(start, Scoring.calculate(start, 0, false, true, List.of(100, 0), List.of()).next());
        assertThrows(IllegalArgumentException.class, () -> Scoring.calculate(start, 0, false, true, List.of(101), List.of()));
        assertThrows(IllegalArgumentException.class, () -> Scoring.calculate(start, 0, false, true, List.of(-1), List.of()));
    }
    @Test void boundsAndInvalidInput() {
        assertEquals(new BigDecimal("1.00"), Scoring.calculate(BigDecimal.ONE, -2, false, false, List.of(0), List.of(2)).next());
        assertEquals(new BigDecimal("103.00"), Scoring.calculate(start, 2, false, false, List.of(100), List.of(-2)).next());
        assertThrows(IllegalArgumentException.class, () -> Scoring.calculate(start, 5, false, false, List.of(), List.of()));
    }
}
