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

    @Doc("Stop vanilla's precipitation snow (ServerLevel.tickPrecipitation): this mod places all snow. Cauldron filling stays vanilla.")
    public boolean replaceVanillaSnow = true;

    @Doc("Stop vanilla's precipitation freezing (ServerLevel.tickPrecipitation): this mod freezes lakes in stages (D4).")
    public boolean replaceVanillaFreeze = true;

    @Doc("Stop Serene Seasons' random snow melt (RandomUpdateHandler.meltInChunk), and its ice melt on lake ice this mod froze.")
    public boolean replaceSereneSeasonsMelt = true;

    @Doc("Snowfall speed against vanilla's 1 layer per 4096 snowing ticks per column (at randomTickSpeed 3). 0.3 = about half the open ground white after one snowy day.")
    public double rateScale = 0.3;

    @Doc("Melt speed against Serene Seasons' melt_percent x melt_rolls of the sub-season.")
    public double meltScale = 1.0;

    @Doc("Most snow layers on open ground on peaks, from y 168 up (1-8). Between y 72 and 168 it rises evenly from valleyLayers.")
    public int maxLayers = 8;

    @Doc("Most snow layers on open ground in valleys, up to y 72 (1 to maxLayers).")
    public int valleyLayers = 2;

    @Doc("Packed paths: the chance per tick that a walking player or mob presses the snow under it down 1 layer, to 1 (0 = off). 0.2 = about 1 layer each time one walks over a block.")
    public double packChance = 0.2;

    @Doc("Most snow layers on top of leaves (0-8).")
    public int canopyMaxLayers = 1;

    @Doc("Snowfall on the ground under leaves, as a share of open ground.")
    public double underTreeFactor = 0.35;

    @Doc("How much drifts change snowfall: each column gets 1 +- this (0 = flat).")
    public double driftStrength = 0.5;

    @Doc("Typical drift size in blocks.")
    public double driftWavelength = 24.0;

    @Doc("Lake ice growth: blocks of frost depth per day per 1.0 of temperature below 0.15. Plains in winter (0.0): about 2 blocks per 8-day sub-season.")
    public double iceFreezeRate = 1.7;

    @Doc("Lake ice thaw: blocks of frost depth lost per day per 1.0 of temperature above 0.15.")
    public double iceThawRate = 1.7;

    @Doc("Deepest water that can freeze, in blocks. Deeper water (oceans, the middle of big lakes) stays open.")
    public double iceDeepCap = 6.0;

    @Doc("Up to this many blocks of random extra depth per column, so the ice edge is ragged instead of a contour line.")
    public double iceEdgeJitter = 1.5;

    @Doc("Frost depth, in blocks, from the ice edge to medium ice and again to solid ice.")
    public double iceStageWidth = 1.0;

    @Doc("Server time per tick per dimension for updating loaded chunks, in microseconds.")
    public int tickBudgetMicros = 500;

    @Doc("A loaded chunk is brought up to date at most once per this many ticks.")
    public int chunkIntervalTicks = 100;

    @Doc("Client only: snow and ice on far LoDs (Voxy), worked out from the server's weather. False leaves far terrain as the LoD mod stored it.")
    public boolean farSnow = true;

    /** Clamps values a hand edit could break. */
    public SnowConfig sanitized() {
        maxLayers = Math.clamp(maxLayers, 1, 8);
        valleyLayers = Math.clamp(valleyLayers, 1, maxLayers);
        canopyMaxLayers = Math.clamp(canopyMaxLayers, 0, 8);
        rateScale = Math.max(0, rateScale);
        meltScale = Math.max(0, meltScale);
        underTreeFactor = Math.clamp(underTreeFactor, 0, 1);
        driftStrength = Math.clamp(driftStrength, 0, 1);
        packChance = Math.clamp(packChance, 0, 1);
        driftWavelength = Math.max(1, driftWavelength);
        tickBudgetMicros = Math.max(0, tickBudgetMicros);
        chunkIntervalTicks = Math.max(1, chunkIntervalTicks);
        iceFreezeRate = Math.max(0, iceFreezeRate);
        iceThawRate = Math.max(0, iceThawRate);
        iceDeepCap = Math.clamp(iceDeepCap, 0, 64);
        iceEdgeJitter = Math.clamp(iceEdgeJitter, 0, 16);
        iceStageWidth = Math.max(0.05, iceStageWidth);
        return this;
    }
}
