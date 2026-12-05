package com.lifeindex;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScoringTest {
    private final BigDecimal start = new BigDecimal("100.00");

    @Test void completedGoalInOfflineMode() {
        assertEquals(new BigDecimal("101.00"), Scoring.calculate(start, 0, false, true, 1, 1, List.of()).next());
    }
    @Test void adaptiveBaselineRewardsImprovement() {
        var score = Scoring.calculate(start, 2, false, false, 1, 1, List.of(0, 0));
        assertEquals(0.5, score.adjustment());
        assertEquals(new BigDecimal("102.50"), score.next());
    }
    @Test void restDayDoesNotChangeIndex() {
        assertEquals(start, Scoring.calculate(start, -2, true, false, 0, 3, List.of(2)).next());
    }
    @Test void noGoalsAndAmbiguousTextAreNeutral() {
        assertEquals(start, Scoring.calculate(start, 0, false, true, 0, 0, List.of(2)).next());
    }
    @Test void boundsAndInvalidInput() {
        assertEquals(new BigDecimal("1.00"), Scoring.calculate(BigDecimal.ONE, -2, false, false, 0, 1, List.of(2)).next());
        assertEquals(new BigDecimal("103.00"), Scoring.calculate(start, 2, false, false, 1, 1, List.of(-2)).next());
        assertThrows(IllegalArgumentException.class, () -> Scoring.calculate(start, 5, false, false, 0, 0, List.of()));
    }
}
