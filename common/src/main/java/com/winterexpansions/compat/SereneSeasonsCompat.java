package com.winterexpansions.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import sereneseasons.api.season.Season;
import sereneseasons.api.season.SeasonHelper;
import sereneseasons.season.SeasonHooks;

/**
 * The only class that touches Serene Seasons (required, D3). {@code SeasonHooks} sits in Serene Seasons' internal
 * package, so a rename there breaks this file alone.
 */
public final class SereneSeasonsCompat {
    /** Sub-seasons in Serene Seasons' order: EARLY_SPRING ... LATE_WINTER. */
    public static final Season.SubSeason[] SUB_SEASONS = Season.SubSeason.values();

    private SereneSeasonsCompat() {}

    public static Season.SubSeason subSeason(Level level) {
        return SeasonHelper.getSeasonState(level).getSubSeason();
    }

    /** Ticks into the current sub-season, from Serene Seasons' cycle position. */
    public static int ticksIntoSubSeason(Level level) {
        var state = SeasonHelper.getSeasonState(level);
        return state.getSeasonCycleTicks() % state.getSubSeasonDuration();
    }

    public static int subSeasonLength(Level level) {
        return SeasonHelper.getSeasonState(level).getSubSeasonDuration();
    }

    /** Temperature of a position in a given sub-season, altitude included (Serene Seasons' own adjustment). */
    public static float temperature(Season.SubSeason subSeason, Holder<Biome> biome, BlockPos pos) {
        return SeasonHooks.getBiomeTemperatureInSeason(subSeason, biome, pos);
    }
}
