package com.winterexpansions.core;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Every tunable number, with its default. Loaded from {@code config/winterexpansions.json} (D6); plain fields so Gson
 * fills them and so LoD clients (D5) can get the same numbers. {@code CONFIG_REFERENCE.md} is generated from the
 * {@link Doc} lines by {@code ConfigReferenceCheck}.
 */
public final class SnowConfig {
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.FIELD)
    public @interface Doc {
        String value();
    }

    @Doc("Stop vanilla's precipitation snow (ServerLevel.tickPrecipitation): this mod places all snow. Freezing and cauldron filling stay vanilla.")
    public boolean replaceVanillaSnow = true;

    @Doc("Stop Serene Seasons' random snow melt (RandomUpdateHandler.meltInChunk); its ice melt stays.")
    public boolean replaceSereneSeasonsMelt = true;

    @Doc("Snowfall speed against vanilla's 1 layer per 4096 snowing ticks per column (at randomTickSpeed 3). 0.1 = snow builds over a whole winter.")
    public double rateScale = 0.1;

    @Doc("Melt speed against Serene Seasons' melt_percent x melt_rolls of the sub-season.")
    public double meltScale = 1.0;

    @Doc("Most snow layers on open ground (1-8).")
    public int maxLayers = 4;

    @Doc("Most snow layers on top of leaves (0-8).")
    public int canopyMaxLayers = 1;

    @Doc("Snowfall on the ground under leaves, as a share of open ground.")
    public double underTreeFactor = 0.35;

    @Doc("How much drifts change snowfall: each column gets 1 +- this (0 = flat).")
    public double driftStrength = 0.5;

    @Doc("Typical drift size in blocks.")
    public double driftWavelength = 24.0;

    @Doc("Server time per tick per dimension for updating loaded chunks, in microseconds.")
    public int tickBudgetMicros = 500;

    @Doc("A loaded chunk is brought up to date at most once per this many ticks.")
    public int chunkIntervalTicks = 100;

    /** Clamps values a hand edit could break. */
    public SnowConfig sanitized() {
        maxLayers = Math.clamp(maxLayers, 1, 8);
        canopyMaxLayers = Math.clamp(canopyMaxLayers, 0, 8);
        rateScale = Math.max(0, rateScale);
        meltScale = Math.max(0, meltScale);
        underTreeFactor = Math.clamp(underTreeFactor, 0, 1);
        driftStrength = Math.clamp(driftStrength, 0, 1);
        driftWavelength = Math.max(1, driftWavelength);
        tickBudgetMicros = Math.max(0, tickBudgetMicros);
        chunkIntervalTicks = Math.max(1, chunkIntervalTicks);
        return this;
    }
}
