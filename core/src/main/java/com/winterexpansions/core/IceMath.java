package com.winterexpansions.core;

/**
 * Lake ice from one number per column: the "frost depth" D, in blocks of water depth. Cold time pushes D up, warm time
 * pulls it down, and D never passes the deep-water cap. A column whose water is shallower than D has ice, and the
 * further below D it is, the thicker the stage. Shallow water (the shore) is the first to pass D on the way up and
 * deep water (the middle) the first to drop out on the way down, so freezing runs shore-first and thawing middle-first
 * without any per-column state.
 */
public final class IceMath {
    public static final int NONE = 0, THIN = 1, MEDIUM = 2, SOLID = 3;

    private IceMath() {}

    /**
     * Frost depth after a sequence of periods (sub-seasons), each with one temperature and a length in ticks.
     *
     * @param start           frost depth before the first period (what the year before left)
     * @param freezeTemp      temperature below which water freezes (vanilla: 0.15, same as snow)
     * @param freezePerTick   depth gained per tick per degree below freezeTemp
     * @param thawPerTick     depth lost per tick per degree above freezeTemp
     * @param cap             deepest water that can ever freeze
     */
    public static double frostDepth(double start, double[] temps, double[] ticks, int periods, double freezeTemp,
                                    double freezePerTick, double thawPerTick, double cap) {
        double d = start;
        for (int i = 0; i < periods; i++) {
            double delta = temps[i] - freezeTemp;
            d += delta < 0 ? -delta * freezePerTick * ticks[i] : -delta * thawPerTick * ticks[i];
            d = Math.max(0, Math.min(cap, d));
        }
        return d;
    }

    /**
     * Ice stage for water of {@code waterDepth} blocks under frost depth {@code frost}. {@code jitterU} in [0, 1)
     * (from the column hash) adds up to {@code jitterBlocks} to the depth, so the ice edge is ragged rather than a
     * contour line. {@code stageWidth}: how much deeper than the edge each thicker stage starts.
     */
    public static int stage(double waterDepth, double frost, double jitterU, double jitterBlocks, double stageWidth) {
        double margin = frost - (waterDepth + jitterU * jitterBlocks);
        if (margin <= 0) return NONE;
        if (margin < stageWidth) return THIN;
        if (margin < 2 * stageWidth) return MEDIUM;
        return SOLID;
    }
}
