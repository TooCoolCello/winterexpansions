package com.winterexpansions.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The snow maths: deterministic, monotonic buildup, vanilla's mean, different every year. */
class PoissonSnowCheck {
    private static final long SALT = 0x5EEDL;

    @Test
    void sameInputsSameLayers() {
        for (int x = -50; x < 50; x++)
            assertEquals(SnowMath.layers(SALT, x, 7, 3, 2.5, 0.4, 8), SnowMath.layers(SALT, x, 7, 3, 2.5, 0.4, 8));
    }

    @Test
    void buildupNeverGoesDownAsSnowFalls() {
        for (int x = 0; x < 2000; x++) {
            int last = 0;
            for (double lambda = 0; lambda <= 12; lambda += 0.05) {
                int now = SnowMath.layers(SALT, x, -x, 1, lambda, 0, 8);
                assertTrue(now >= last, "column " + x + " lost snow at lambda " + lambda);
                last = now;
            }
        }
    }

    @Test
    void meltNeverAddsSnow() {
        for (int x = 0; x < 2000; x++) {
            int last = Integer.MAX_VALUE;
            for (double melt = 0; melt <= 12; melt += 0.05) {
                int now = SnowMath.layers(SALT, x, x, 1, 6, melt, 8);
                assertTrue(now <= last, "column " + x + " gained snow while melting");
                last = now;
            }
        }
    }

    @Test
    void meanMatchesVanillaRate() {
        // 4096 snowing ticks = one expected layer, like vanilla's 1/16 chunk roll over 256 columns.
        assertEquals(SnowMath.VANILLA_TICKS_PER_LAYER, SnowMath.ticksPerLayer(3));
        double lambda = 3 * 4096 / SnowMath.VANILLA_TICKS_PER_LAYER;
        long sum = 0;
        int n = 100_000;
        for (int i = 0; i < n; i++) sum += SnowMath.inversePoisson(SnowMath.unit(SnowMath.columnHash(SALT, i, i * 31, 0, 0)), lambda, 1000);
        assertEquals(lambda, (double) sum / n, 0.03);
        // Coverage after one expected layer: 1 - e^-1.
        int covered = 0;
        for (int i = 0; i < n; i++) if (SnowMath.layers(SALT, i, 0, 0, 1.0, 0, 8) > 0) covered++;
        assertEquals(1 - Math.exp(-1), (double) covered / n, 0.01);
    }

    @Test
    void capHolds() {
        for (int x = 0; x < 1000; x++) assertTrue(SnowMath.layers(SALT, x, 0, 0, 500, 0, 4) <= 4);
        assertEquals(4, SnowMath.inversePoisson(0.5, 10_000, 4));
    }

    @Test
    void everyYearLooksDifferent() {
        int differ = 0;
        for (int x = 0; x < 1000; x++) if (SnowMath.layers(SALT, x, 0, 1, 2, 0, 8) != SnowMath.layers(SALT, x, 0, 2, 2, 0, 8)) differ++;
        assertTrue(differ > 400, "only " + differ + " of 1000 columns changed between years");
    }

    @Test
    void driftNoiseIsSmoothAndInRange() {
        for (int x = 0; x < 200; x++) {
            double a = SnowMath.driftNoise(SALT, x, 5, 20), b = SnowMath.driftNoise(SALT, x + 1, 5, 20);
            assertTrue(a >= 0 && a <= 1);
            assertTrue(Math.abs(a - b) < 0.15, "jump between neighbours at x " + x);
        }
    }
}
