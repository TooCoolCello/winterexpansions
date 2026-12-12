package com.winterexpansions.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Lake ice order: shore first, middle thaws first, deep water past the cap never freezes, stages nest. */
class FreezeOrderCheck {
    private static final double FREEZE_T = 0.15, RATE = 1e-4, CAP = 6, JITTER = 0, WIDTH = 1;

    private static double frostAfter(double temp, long ticks, double start) {
        // Prefix of cold time to reach `start`, then the period itself.
        double[] temps = {-0.5, temp};
        double[] t = {start / (0.65 * RATE), ticks};
        return IceMath.frostDepth(0, temps, t, 2, FREEZE_T, RATE, RATE, CAP);
    }

    @Test
    void shoreFreezesBeforeMiddle() {
        double[] temps = {-0.5};
        for (long ticks = 0; ticks < 200_000; ticks += 1000) {
            double d = IceMath.frostDepth(0, temps, new double[] {ticks}, 1, FREEZE_T, RATE, RATE, CAP);
            for (int depth = 1; depth < 10; depth++)
                assertTrue(IceMath.stage(depth, d, 0, JITTER, WIDTH) <= IceMath.stage(depth - 1, d, 0, JITTER, WIDTH),
                    "deeper water has thicker ice at frost " + d);
        }
    }

    @Test
    void middleThawsFirst() {
        double d0 = frostAfter(-0.5, 0, CAP);
        assertTrue(IceMath.stage(5, d0, 0, JITTER, WIDTH) > 0, "setup: depth 5 should be frozen");
        // Warm up gradually: the first column to lose its ice must be the deepest frozen one.
        int lastDeepestFrozen = 6;
        for (long ticks = 0; ticks < 100_000; ticks += 500) {
            double d = frostAfter(0.8, ticks, CAP);
            int deepest = -1;
            for (int depth = 0; depth <= 6; depth++) if (IceMath.stage(depth, d, 0, JITTER, WIDTH) > 0) deepest = depth;
            assertTrue(deepest <= lastDeepestFrozen);
            for (int depth = 0; depth < deepest; depth++)
                assertTrue(IceMath.stage(depth, d, 0, JITTER, WIDTH) > 0, "shallow water thawed before deep at frost " + d);
            lastDeepestFrozen = deepest;
        }
        assertEquals(-1, lastDeepestFrozen, "everything should thaw in the end");
    }

    @Test
    void pastTheCapNeverFreezes() {
        double d = IceMath.frostDepth(0, new double[] {-2}, new double[] {1e12}, 1, FREEZE_T, RATE, RATE, CAP);
        assertEquals(CAP, d);
        assertEquals(IceMath.NONE, IceMath.stage(CAP, d, 0, JITTER, WIDTH));
        assertEquals(IceMath.NONE, IceMath.stage(CAP + 20, d, 0.9, 2, WIDTH));
    }

    @Test
    void stagesNestAndThickenWithFrost() {
        for (int depth = 0; depth < 5; depth++) {
            int last = IceMath.NONE;
            for (double d = 0; d <= CAP; d += 0.01) {
                int s = IceMath.stage(depth, d, 0.3, 1, WIDTH);
                assertTrue(s >= last && s - last <= 1, "stage skipped or went back at depth " + depth);
                last = s;
            }
        }
    }

    @Test
    void aFrozenStartCarriesOver() {
        // a year that never warms keeps the frost the year before left; a warm one takes it away
        assertEquals(CAP, IceMath.frostDepth(CAP, new double[] {-0.5}, new double[] {1000}, 1, FREEZE_T, RATE, RATE, CAP));
        assertEquals(0, IceMath.frostDepth(CAP, new double[] {0.8}, new double[] {1e6}, 1, FREEZE_T, RATE, RATE, CAP));
    }

    @Test
    void warmWaterNeverFreezes() {
        double d = IceMath.frostDepth(0, new double[] {0.8, 0.3}, new double[] {1_000_000, 1_000_000}, 2, FREEZE_T, RATE, RATE, CAP);
        assertEquals(0, d);
    }
}
