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
     * Each sub-season's draws come from a smooth field (D27): neighbouring columns draw nearly the same, so the blanket
     * steps by one layer at a time instead of speckling. Draws stay independent between sub-seasons, so a winter's
     * total is still one Poisson draw of its summed rate (one shared draw would leave the same spots bare all winter).
     *
     * @param snow expected layers fallen per sub-season (snowing ticks / 4096 x every multiplier); 0 where warm
     * @param melt expected melt hits per sub-season; 0 where cold
     * @param start layers already lying when the year begins: the snow left at the end of the year before (D31), so
     *              this year's melt takes it too
     */
    public static int layers(long salt, int x, int z, int year, double[] snow, double[] melt, int cap, int start) {
        int n = Math.min(cap, start);
        for (int i = 0; i < snow.length; i++) {
            // a full column takes no more snow and a bare one loses nothing: those draws are skipped (D32)
            if (snow[i] > 0 && n < cap) n = Math.min(cap, n + inversePoisson(blanketUnit(salt, x, z, year, 16 + 2 * i, BLANKET), snow[i], cap));
            if (melt[i] > 0 && n > 0) n = Math.max(0, n - inversePoisson(blanketUnit(salt, x, z, year, 17 + 2 * i, BLANKET), melt[i], cap));
        }
        return n;
    }

    /** The snow line (D28): ground at or below this height holds the valley depth... */
    public static final int VALLEY_Y = 72;
    /** ...and at or above this one the peak depth, rising evenly between. */
    public static final int PEAK_Y = 168;
    /** Stream of the smooth field that dithers the depth steps of the snow line. */
    public static final int CAP_STREAM = 8;

    /**
     * Most layers ground at height {@code y} holds (D28): {@code valley} up to {@link #VALLEY_Y}, {@code peak} from
     * {@link #PEAK_Y}, linear between. {@code u} (in [0, 1), smooth from column to column) picks the whole number, so the
     * mean is exact and the line where the depth steps up wanders instead of following one contour.
     */
    public static int groundCap(int y, double u, int valley, int peak) {
        double c = valley + (peak - valley) * Math.clamp((y - VALLEY_Y) / (double) (PEAK_Y - VALLEY_Y), 0.0, 1.0);
        return Math.min(peak, (int) (c + u));
    }

    /**
     * Share of the logged melt a warm column gets, by how far its temperature is above snowing (D28): slow just above
     * it, full from 0.5 above. Like lake ice's thaw (D14). The floor keeps a spot near the line from holding snow all
     * summer. ponytail: fixed numbers; make them config if packs ask.
     */
    public static double meltShare(double warmth) {
        return Math.clamp(warmth / 0.5, 0.1, 1.0);
    }

    /** Lattice spacing in blocks of the snow and melt draws (D27). */
    public static final double BLANKET = 8; // ponytail: fixed; measured: >1-layer steps 0.3% at cap 4, 1.6% at cap 8

    /**
     * Uniform in [0, 1) for a column, smooth from column to column (D27): a Gaussian field over a lattice {@code spacing}
     * blocks apart, bilinear with smoothstep weights and rescaled so every column is standard normal again, through the
     * normal CDF. Each column alone still draws uniformly, so the mean snow stays vanilla's.
     */
    public static double blanketUnit(long salt, int x, int z, int year, int stream, double spacing) {
        double fx = x / spacing, fz = z / spacing;
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = smooth(fx - x0), tz = smooth(fz - z0);
        double wa = (1 - tx) * (1 - tz), wb = tx * (1 - tz), wc = (1 - tx) * tz, wd = tx * tz;
        double g = wa * gauss(columnHash(salt, x0, z0, year, stream)) + wb * gauss(columnHash(salt, x0 + 1, z0, year, stream))
            + wc * gauss(columnHash(salt, x0, z0 + 1, year, stream)) + wd * gauss(columnHash(salt, x0 + 1, z0 + 1, year, stream));
        return normalCdf(g / Math.sqrt(wa * wa + wb * wb + wc * wc + wd * wd));
    }

    /** About standard normal from one hash: its four 16-bit quarters summed (Irwin-Hall), rescaled. */
    private static double gauss(long h) {
        double s = 0;
        for (int i = 0; i < 4; i++, h >>>= 16) s += (h & 0xFFFF) + 0.5;
        return (s / 65536 - 2) * SQRT3;
    }

    private static final double SQRT3 = Math.sqrt(3);

    /** Standard normal CDF within 2e-4 (a logistic with a cubic term), below 1. */
    private static double normalCdf(double z) {
        return Math.min(1 / (1 + Math.exp(-(1.5976 * z + 0.070566 * z * z * z))), Math.nextDown(1.0));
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
