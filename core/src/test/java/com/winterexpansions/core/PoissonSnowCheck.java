package com.winterexpansions.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The snow maths: deterministic, monotonic buildup, vanilla's mean, different every year. */
class PoissonSnowCheck {
    private static final long SALT = 0x5EEDL;

    /** Snow in sub-season 0, melt in sub-season 1 (a winter, then a spring). */
    private static int layers(int x, int z, int year, double snow, double melt, int cap) {
        double[] s = new double[12], m = new double[12];
        s[0] = snow;
        m[1] = melt;
        return SnowMath.layers(SALT, x, z, year, s, m, cap, 0);
    }

    @Test
    void sameInputsSameLayers() {
        for (int x = -50; x < 50; x++)
            assertEquals(layers(x, 7, 3, 2.5, 0.4, 8), layers(x, 7, 3, 2.5, 0.4, 8));
    }

    @Test
    void buildupNeverGoesDownAsSnowFalls() {
        for (int x = 0; x < 2000; x++) {
            int last = 0;
            for (double lambda = 0; lambda <= 12; lambda += 0.05) {
                int now = layers(x, -x, 1, lambda, 0, 8);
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
                int now = layers(x, x, 1, 6, melt, 8);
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
        for (int i = 0; i < n; i++) if (layers(i, 0, 0, 1.0, 0, 8) > 0) covered++;
        assertEquals(1 - Math.exp(-1), (double) covered / n, 0.01);
    }

    @Test
    void capHolds() {
        for (int x = 0; x < 1000; x++) assertTrue(layers(x, 0, 0, 500, 0, 4) <= 4);
        assertEquals(4, SnowMath.inversePoisson(0.5, 10_000, 4));
    }

    @Test
    void everyYearLooksDifferent() {
        int differ = 0;
        for (int x = 0; x < 1000; x++) if (layers(x, 0, 1, 2, 0, 8) != layers(x, 0, 2, 2, 0, 8)) differ++;
        assertTrue(differ > 400, "only " + differ + " of 1000 columns changed between years");
    }

    @Test
    void meltNeverRunsAheadOfSnow() {
        // D8: an autumn's melt must not cancel the winter after it.
        for (int x = 0; x < 2000; x++) {
            double[] s = new double[12], m = new double[12];
            s[4] = 3;
            int noMelt = SnowMath.layers(SALT, x, 0, 1, s, m, 4, 0);
            m[0] = m[1] = m[2] = 200; // early, mid and late autumn: Serene Seasons' default melt is about this
            assertEquals(noMelt, SnowMath.layers(SALT, x, 0, 1, s, m, 4, 0), "autumn melt took winter snow at column " + x);
            m[6] = 200; // spring
            assertEquals(0, SnowMath.layers(SALT, x, 0, 1, s, m, 4, 0), "spring left snow at column " + x);
        }
    }

    @Test
    void lastYearsSnowMeltsThisYear() {
        // D31: snow left from the year before lies until this year's melt, which takes it like this year's own.
        for (int x = 0; x < 2000; x++) {
            double[] s = new double[12], m = new double[12];
            assertEquals(3, SnowMath.layers(SALT, x, 0, 1, s, m, 4, 3), "carried snow lost at column " + x);
            assertEquals(4, SnowMath.layers(SALT, x, 0, 1, s, m, 4, 9), "carried snow above the cap at column " + x);
            s[4] = 3;
            m[6] = 200; // spring
            assertEquals(0, SnowMath.layers(SALT, x, 0, 1, s, m, 4, 3), "spring left carried snow at column " + x);
        }
    }

    @Test
    void snowAfterAMeltBuildsAgain() {
        int covered = 0;
        for (int x = 0; x < 2000; x++) {
            double[] s = new double[12], m = new double[12];
            s[3] = 4;
            m[4] = 200;
            s[5] = 4; // a cold snap after a thaw
            if (SnowMath.layers(SALT, x, 0, 1, s, m, 4, 0) > 0) covered++;
        }
        assertTrue(covered > 1800, "only " + covered + " of 2000 columns had snow after the cold snap");
    }

    @Test
    void blanketStepsOneLayerAtATime() {
        // D27: neighbours on open ground rarely differ by more than one layer; each column alone still draws uniformly.
        for (int cap : new int[] {4, 8}) {
            int n = 256, big = 0;
            int[][] g = new int[n][n];
            for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) g[x][z] = layers(x, z, 1, 4, 0, cap);
            for (int x = 0; x < n - 1; x++) for (int z = 0; z < n - 1; z++) {
                if (Math.abs(g[x][z] - g[x + 1][z]) > 1) big++;
                if (Math.abs(g[x][z] - g[x][z + 1]) > 1) big++;
            }
            double share = big / (2.0 * (n - 1) * (n - 1));
            assertTrue(share < (cap == 4 ? 0.006 : 0.025), "cap " + cap + ": " + share + " of neighbour pairs jump more than a layer");
        }
        int[] tenths = new int[10];
        for (int x = 0; x < 600; x++) for (int z = 0; z < 600; z++) tenths[(int) (SnowMath.blanketUnit(SALT, x, z, 2, 16, SnowMath.BLANKET) * 10)]++;
        for (int t : tenths) assertEquals(0.1, t / 360_000.0, 0.01);
    }

    @Test
    void aWholeWinterLeavesLittleBareGround() {
        // Three winter sub-seasons at one expected layer each: bare like one draw of 3 (e^-3), not the same spots bare
        // every month (e^-1). Columns 17 apart, past the blanket's lattice, so the samples are about independent.
        double[] s = new double[12], m = new double[12];
        s[3] = s[4] = s[5] = 1;
        int n = 40_000, bare = 0;
        for (int i = 0; i < n; i++) if (SnowMath.layers(SALT, (i % 200) * 17, (i / 200) * 17, 1, s, m, 1000, 0) == 0) bare++;
        assertEquals(Math.exp(-3), (double) bare / n, 0.006);
    }

    @Test
    void snowLineRisesFromValleyToPeak() {
        // D28: valley depth low down, peak depth high up, the even mean between, never a jump of two between neighbours.
        for (int x = 0; x < 500; x++) {
            assertEquals(2, SnowMath.groundCap(64, SnowMath.blanketUnit(SALT, x, 0, 0, SnowMath.CAP_STREAM, SnowMath.BLANKET), 2, 8));
            assertEquals(8, SnowMath.groundCap(200, SnowMath.blanketUnit(SALT, x, 0, 0, SnowMath.CAP_STREAM, SnowMath.BLANKET), 2, 8));
        }
        int mid = (SnowMath.VALLEY_Y + SnowMath.PEAK_Y) / 2;
        long sum = 0;
        int n = 0;
        for (int x = 0; x < 400; x++) for (int z = 0; z < 400; z++, n++) {
            int y = mid + (x + z) / 40; // a gentle slope
            int here = SnowMath.groundCap(y, SnowMath.blanketUnit(SALT, x, z, 0, SnowMath.CAP_STREAM, SnowMath.BLANKET), 2, 8);
            int east = SnowMath.groundCap(mid + (x + 1 + z) / 40, SnowMath.blanketUnit(SALT, x + 1, z, 0, SnowMath.CAP_STREAM, SnowMath.BLANKET), 2, 8);
            assertTrue(Math.abs(here - east) <= 1, "cap jumps two at " + x + "," + z);
            if ((x + z) / 40 == 0) sum += here;
        }
        long count = 0;
        for (int x = 0; x < 400; x++) for (int z = 0; z < 400; z++) if ((x + z) / 40 == 0) count++;
        assertEquals(2 + 6 * (mid - SnowMath.VALLEY_Y) / (double) (SnowMath.PEAK_Y - SnowMath.VALLEY_Y), (double) sum / count, 0.1);
    }

    @Test
    void meltIsSlowNearTheSnowLine() {
        assertEquals(0.1, SnowMath.meltShare(0.001), 1e-9);
        assertEquals(0.5, SnowMath.meltShare(0.25), 1e-9);
        assertEquals(1, SnowMath.meltShare(0.6), 1e-9);
        for (double w = 0; w < 1; w += 0.01) assertTrue(SnowMath.meltShare(w + 0.01) >= SnowMath.meltShare(w));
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
