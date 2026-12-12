package com.winterexpansions.core;

/**
 * Deterministic snow depth per column. No Minecraft types: the server, every client and every LoD adapter run this
 * same code on the same inputs and get the same answer.
 *
 * <p>Vanilla adds a snow layer to a random column of each chunk with chance 1/16 per tick while it snows, so a column
 * gets layers at rate 1/4096 per snowing tick: a Poisson process. Instead of rolling dice per tick, each column draws
 * one uniform number u from a hash of (salt, x, z, year) and the layer count is the inverse Poisson CDF of u at the
 * column's accumulated lambda. For a fixed u that count never goes down as lambda grows, so buildup is monotonic and
 * revisiting a chunk later gives exactly what ticking it all along would have looked like statistically.
 */
public final class SnowMath {
    /**
     * Snowing ticks per expected layer in vanilla at the default randomTickSpeed 3. 1.21.1 ServerLevel.tickChunk
     * rolls nextInt(48) == 0 randomTickSpeed times per chunk per tick, then tickPrecipitation picks one of 256 columns:
     * 48 x 256 / 3 = 4096 (javap-checked on the NeoForge 21.1.263 jar).
     */
    public static final double VANILLA_TICKS_PER_LAYER = 4096.0;

    private SnowMath() {}

    /** Vanilla's snowing ticks per expected layer at a given randomTickSpeed (0 = never). */
    public static double ticksPerLayer(int randomTickSpeed) {
        return randomTickSpeed <= 0 ? Double.POSITIVE_INFINITY : 48.0 * 256.0 / randomTickSpeed;
    }

    /** SplitMix64 finaliser: good avalanche, cheap. */
    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Hash of a column for one snow year and one purpose ({@code stream} keeps snow, melt and ice draws independent). */
    public static long columnHash(long salt, int x, int z, int year, int stream) {
        long h = mix(salt ^ 0x9E3779B97F4A7C15L * (stream + 1));
        h = mix(h ^ (x * 0x632BE59BD9B4E019L));
        h = mix(h ^ (z * 0x85157AF5L));
        return mix(h ^ year);
    }

    /** Uniform in [0, 1) from the top 53 bits. */
    public static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }

    /**
     * Smallest k with P(X <= k) >= u for X ~ Poisson(lambda), capped at {@code cap} (the loop stops there, so the cost
     * is at most cap + 1 steps).
     */
    public static int inversePoisson(double u, double lambda, int cap) {
        if (lambda <= 0) return 0;
        if (lambda > 700) return cap; // exp(-lambda) underflows; P(X < cap) is 0 for any sane cap
        double p = Math.exp(-lambda);
        double cdf = p;
        int k = 0;
        while (cdf < u && k < cap) {
            k++;
            p *= lambda / k;
            cdf += p;
        }
        return k;
    }

    /**
     * Layers of snow on a column in one snow year, walking its sub-seasons in order (D8, replaces D3's whole-year
     * fallen minus melted): each sub-season first adds its own snow draw (capped at {@code cap}), then removes its own
     * melt draw (never below 0). Melt only takes snow that already fell. A column is either cold (snow) or warm (melt)
     * in one sub-season, and only the current sub-season's totals grow, so the count moves one way as the log grows.
     *
     * @param snow expected layers fallen per sub-season (snowing ticks / 4096 x every multiplier); 0 where warm
     * @param melt expected melt hits per sub-season; 0 where cold
     */
    public static int layers(long salt, int x, int z, int year, double[] snow, double[] melt, int cap) {
        int n = 0;
        for (int i = 0; i < snow.length; i++) {
            if (snow[i] > 0) n = Math.min(cap, n + inversePoisson(unit(columnHash(salt, x, z, year, 16 + 2 * i)), snow[i], cap));
            if (melt[i] > 0) n = Math.max(0, n - inversePoisson(unit(columnHash(salt, x, z, year, 17 + 2 * i)), melt[i], cap));
        }
        return n;
    }

    /**
     * Smooth value noise in [0, 1] with features about {@code wavelength} blocks across (drifts). Bilinear over a
     * hashed lattice with smoothstep weights.
     */
    public static double driftNoise(long salt, int x, int z, double wavelength) {
        double fx = x / wavelength, fz = z / wavelength;
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = smooth(fx - x0), tz = smooth(fz - z0);
        double a = unit(columnHash(salt, x0, z0, 0, 7)), b = unit(columnHash(salt, x0 + 1, z0, 0, 7));
        double c = unit(columnHash(salt, x0, z0 + 1, 0, 7)), d = unit(columnHash(salt, x0 + 1, z0 + 1, 0, 7));
        return lerp(tz, lerp(tx, a, b), lerp(tx, c, d));
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double lerp(double t, double a, double b) {
        return a + t * (b - a);
    }
}
