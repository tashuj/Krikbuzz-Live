package com.krikbuzz.sim;

import com.krikbuzz.domain.BallEntity;
import java.util.List;

/** Mutable innings state rebuilt by replaying stored balls, so any instance can continue a match. */
public class InningsState {
    public int runs, wickets, legal;
    public int striker = 0, nonStriker = 1, nextBatter = 2;

    public static InningsState replay(List<BallEntity> balls) {
        InningsState s = new InningsState();
        for (BallEntity b : balls) s.apply(b.runsBat, b.totalRuns(), b.legal, b.wicket);
        return s;
    }

    public void apply(int runsBat, int total, boolean isLegal, boolean wicket) {
        runs += total;
        if (wicket) {
            wickets++;
            if (wickets < 10) striker = nextBatter++;
        } else if (runsBat % 2 == 1) {
            swap();
        }
        if (isLegal) {
            legal++;
            if (legal % 6 == 0) swap(); // end of over: batters change ends
        }
    }

    private void swap() { int t = striker; striker = nonStriker; nonStriker = t; }
}
