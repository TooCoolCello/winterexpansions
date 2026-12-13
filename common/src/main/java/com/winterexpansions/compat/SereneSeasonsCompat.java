package com.winterexpansions.compat;

import com.winterexpansions.mixin.BiomeAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import sereneseasons.api.season.Season;
import sereneseasons.api.season.SeasonHelper;
import sereneseasons.init.ModConfig;
import sereneseasons.init.ModTags;
import sereneseasons.season.SeasonHooks;

/**
 * The only class that touches Serene Seasons (required, D3). {@code SeasonHooks}, {@code ModConfig} and
 * {@code ModTags} sit in Serene Seasons' internal packages, so a rename there breaks this file alone.
 */
public final class SereneSeasonsCompat {
    /** Sub-seasons in Serene Seasons' order: EARLY_SPRING ... LATE_WINTER. */
    public static final Season.SubSeason[] SUB_SEASONS = Season.SubSeason.values();
    /** The snow year starts at EARLY_AUTUMN (D3), so one year holds one winter and its melt. */
    public static final int SNOW_YEAR_START = Season.SubSeason.EARLY_AUTUMN.ordinal();

    private SereneSeasonsCompat() {}

    public static Season.SubSeason subSeason(Level level) {
        return SeasonHelper.getSeasonState(level).getSubSeason();
    }

    /** 0 = EARLY_AUTUMN ... 11 = LATE_SUMMER. */
    public static int snowYearIndex(Level level) {
        return Math.floorMod(subSeason(level).ordinal() - SNOW_YEAR_START, 12);
    }

    public static Season.SubSeason subSeasonAtSnowYearIndex(int index) {
        return SUB_SEASONS[(index + SNOW_YEAR_START) % 12];
    }

    /** Serene Seasons has seasons in this dimension (its dimension whitelist). */
    public static boolean hasSeasons(Level level) {
        return ModConfig.seasons.isDimensionWhitelisted(level.dimension());
    }

    /** Ticks into the current sub-season, from Serene Seasons' cycle position. */
    public static int ticksIntoSubSeason(Level level) {
        var state = SeasonHelper.getSeasonState(level);
        return state.getSeasonCycleTicks() % state.getSubSeasonDuration();
    }

    public static int subSeasonLength(Level level) {
        return SeasonHelper.getSeasonState(level).getSubSeasonDuration();
    }

    /**
     * Temperature of a position in a given sub-season, altitude included (Serene Seasons' own adjustment). Biomes on
     * Serene Seasons' blacklist keep their vanilla temperature, as in its own melt check (getBiomeTemperature gives
     * exactly that for them, whatever the sub-season).
     */
    public static float temperature(Level level, Season.SubSeason subSeason, Holder<Biome> biome, BlockPos pos) {
        if (biome.is(ModTags.Biomes.BLACKLISTED_BIOMES)) return SeasonHooks.getBiomeTemperature(level, biome, pos);
        return SeasonHooks.getBiomeTemperatureInSeason(subSeason, biome, pos);
    }

    /**
     * {@code out[i]} = {@link #temperature} in snow-year sub-season {@code i}: all 12 for one vanilla temperature lookup
     * instead of 12 (the lookups were over half the snow updater's time). Mirrors
     * {@code SeasonHooks.getBiomeTemperatureInSeason} of Serene Seasons 10.1.0.9: tropical, blacklisted and hot (base
     * above 0.8) biomes keep the vanilla temperature, the rest add the sub-season's biomeTempAdjustment, clamped to
     * [-0.5, 2]. A GameTest checks it against {@link #temperature} for every biome, so a change on Serene Seasons' side
     * fails the gate.
     */
    public static void temperatures(Holder<Biome> biome, BlockPos pos, double[] out) {
        temperatures(biome, seasonal(biome), adjustments(), pos, out);
    }

    /**
     * {@link #temperatures(Holder, BlockPos, double[])} with {@code seasonal} and {@code adjust} worked out once by the
     * caller, for a sweep over many columns (D32).
     */
    public static void temperatures(Holder<Biome> biome, boolean seasonal, float[] adjust, BlockPos pos, double[] out) {
        float t = ((BiomeAccessor) (Object) biome.value()).winterexpansions$heightAdjustedTemperature(pos);
        for (int i = 0; i < 12; i++) out[i] = seasonal ? Mth.clamp(t + adjust[i], -0.5F, 2.0F) : t;
    }

    /** Whether the seasons move this biome's temperature: not tropical, blacklisted or hot (base above 0.8) biomes. */
    public static boolean seasonal(Holder<Biome> biome) {
        return biome.value().getBaseTemperature() <= 0.8F && !biome.is(ModTags.Biomes.TROPICAL_BIOMES)
            && !biome.is(ModTags.Biomes.BLACKLISTED_BIOMES);
    }

    /** Serene Seasons' biomeTempAdjustment of each snow-year sub-season, from its config as it is now. */
    public static float[] adjustments() {
        float[] a = new float[12];
        for (int i = 0; i < 12; i++) a[i] = ModConfig.seasons.getSeasonProperties(subSeasonAtSnowYearIndex(i)).biomeTempAdjustment();
        return a;
    }

    /** Serene Seasons' melt chance per column per tick in a sub-season: melt_percent x melt_rolls / 256 (one random column per roll). */
    public static double meltPerTick(Season.SubSeason subSeason) {
        var p = ModConfig.seasons.getSeasonProperties(subSeason);
        return p.meltChance() / 100.0 * p.meltRolls() / 256.0;
    }
}
