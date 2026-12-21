package com.krikbuzz.sim;

import java.util.Random;
import org.springframework.stereotype.Component;

/** Weighted random cricket outcomes. Pure apart from the Random source, so it is easy to test. */
@Component
public class BallGenerator {
    private final Random rnd;

    public BallGenerator() { this(new Random()); }
    public BallGenerator(Random rnd) { this.rnd = rnd; }

    public Delivery next(InningsContext ctx) {
        double r = rnd.nextDouble();
        if (r < 0.04) return ctx.delivery(0, "wide", false, null);
        if (r < 0.065) return ctx.delivery(pick(new int[]{0, 0, 1, 4, 6}), "noball", false, null);
        if (rnd.nextDouble() < 0.055) {
            String[] kinds = {"bowled", "caught", "caught", "lbw", "run out", "stumped"};
            return ctx.delivery(0, null, true, kinds[rnd.nextInt(kinds.length)]);
        }
        // runs off the bat: dot 30, 1:28, 2:9, 3:1, 4:21, 6:11 (weights)
        int x = rnd.nextInt(100);
        int runs = x < 30 ? 0 : x < 58 ? 1 : x < 67 ? 2 : x < 68 ? 3 : x < 89 ? 4 : 6;
        return ctx.delivery(runs, null, false, null);
    }

    private int pick(int[] a) { return a[rnd.nextInt(a.length)]; }
}
