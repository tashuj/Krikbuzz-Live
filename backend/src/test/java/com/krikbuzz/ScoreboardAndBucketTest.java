package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.*;

import com.krikbuzz.sim.Bucket;
import com.krikbuzz.sim.InningsState;
import com.krikbuzz.sim.Scoreboard;
import org.junit.jupiter.api.Test;

class ScoreboardAndBucketTest {
    @Test void oversCountLegalBallsOnly() {
        assertEquals("0.0", Scoreboard.overs(0));
        assertEquals("1.4", Scoreboard.overs(10));
        assertEquals("3.0", Scoreboard.overs(18));
    }

    @Test void runRateIsRunsPerOver() {
        assertEquals(0.0, Scoreboard.runRate(5, 0));
        assertEquals(6.0, Scoreboard.runRate(6, 6));
        assertEquals(7.5, Scoreboard.runRate(15, 12));
        assertEquals(4.8, Scoreboard.runRate(8, 10));
    }

    @Test void widesAddRunsButNotBalls() {
        InningsState s = new InningsState();
        s.apply(0, 1, false, false);           // wide
        s.apply(4, 5, false, false);           // no-ball + 4 off the bat
        s.apply(1, 1, true, false);            // single
        assertEquals(7, s.runs);
        assertEquals(1, s.legal);
        assertEquals("0.1", Scoreboard.overs(s.legal));
    }

    @Test void wicketBringsInNextBatterAndEndOfOverSwapsStrike() {
        InningsState s = new InningsState();
        s.apply(0, 0, true, true);
        assertEquals(1, s.wickets);
        assertEquals(2, s.striker);
        for (int i = 0; i < 5; i++) s.apply(0, 0, true, false);
        assertEquals(6, s.legal);
        assertEquals(1, s.striker, "strike rotates at the end of the over");
    }

    @Test void bucketBoundaries() {
        assertEquals(Bucket.LOW, Bucket.ofRuns(0));
        assertEquals(Bucket.LOW, Bucket.ofRuns(5));
        assertEquals(Bucket.MID, Bucket.ofRuns(6));
        assertEquals(Bucket.MID, Bucket.ofRuns(10));
        assertEquals(Bucket.HIGH, Bucket.ofRuns(11));
    }

    @Test void predictionScoring() {
        assertEquals(10, Bucket.score(Bucket.MID, Bucket.MID));
        assertEquals(3, Bucket.score(Bucket.LOW, Bucket.MID));
        assertEquals(3, Bucket.score(Bucket.HIGH, Bucket.MID));
        assertEquals(0, Bucket.score(Bucket.LOW, Bucket.HIGH));
        assertTrue(Bucket.parse("6-10").isPresent());
        assertTrue(Bucket.parse("7-9").isEmpty());
    }
}
