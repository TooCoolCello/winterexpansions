package com.winterexpansions.snow;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.compat.SereneSeasonsCompat;
import com.winterexpansions.core.SnowMath;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What the sky did in one dimension, per sub-season of each snow year (D3): expected snow layers fallen on an open
 * column (snowing ticks / vanilla's ticks per layer x rateScale) and expected melt hits on a warm column (Serene
 * Seasons' melt chance x meltScale per tick). Whether a column was cold in a sub-season is decided per column later,
 * so the log is the same for every column. Saved as {@code data/winterexpansions_weather.dat} in each dimension.
 */
public final class WeatherLog extends SavedData {
    static final String NAME = "winterexpansions_weather";

    /** Snow years since the log started; one year = EARLY_AUTUMN to LATE_SUMMER. */
    int year;
    /** The current year's totals, by snow-year sub-season index (0 = EARLY_AUTUMN). */
    final SnowMark.Totals now = new SnowMark.Totals();
    /** Every finished year's totals: a chunk unloaded for several years catches up through each. */
    // ponytail: kept forever (288 bytes a year); prune to the oldest mark still saved if this ever matters.
    final Int2ObjectOpenHashMap<SnowMark.Totals> past = new Int2ObjectOpenHashMap<>();
    private int lastIndex = -1;

    public static WeatherLog of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(WeatherLog::new, WeatherLog::load, null), NAME); // null: no DataFixer type
    }

    /** Once per server tick, in dimensions with seasons. */
    void tick(ServerLevel level) {
        int index = SereneSeasonsCompat.snowYearIndex(level);
        // A new year only when the season comes back from the spring/summer half (6-11) into autumn/winter (0-5): the
        // natural wrap after LATE_SUMMER. A season set back inside one half (late winter to early autumn, as a time
        // set does) continues the year, so the snow lying then still melts in spring.
        if (lastIndex >= 6 && index < 6) newYear();
        lastIndex = index;
        now.ticks()[index]++;
        var cfg = WinterExpansions.config();
        if (level.isRaining()) {
            int speed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
            now.snow()[index] += cfg.rateScale / SnowMath.ticksPerLayer(speed);
        }
        now.melt()[index] += cfg.meltScale * SereneSeasonsCompat.meltPerTick(SereneSeasonsCompat.subSeasonAtSnowYearIndex(index));
        setDirty();
    }

    /** Ends the current year: its totals go into the past, the new year starts empty. Public for the GameTests. */
    public void newYear() {
        past.put(year, now.copy());
        year++;
        java.util.Arrays.fill(now.snow(), 0);
        java.util.Arrays.fill(now.melt(), 0);
        java.util.Arrays.fill(now.ticks(), 0);
        setDirty();
    }

    public int year() {
        return year;
    }

    /** The current year's totals, live: the loader's GameTests set them directly. */
    public SnowMark.Totals now() {
        return now;
    }

    /** The totals of a year as they are now (current or finished); null for a year the log never saw. */
    public SnowMark.Totals totals(int y) {
        return y == year ? now : past.get(y);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("year", year);
        tag.putInt("lastIndex", lastIndex);
        tag.put("now", now.toTag());
        ListTag list = new ListTag();
        for (var e : past.int2ObjectEntrySet()) {
            CompoundTag t = e.getValue().toTag();
            t.putInt("year", e.getIntKey());
            list.add(t);
        }
        tag.put("past", list);
        return tag;
    }

    private static WeatherLog load(CompoundTag tag, HolderLookup.Provider registries) {
        WeatherLog log = new WeatherLog();
        log.year = tag.getInt("year");
        log.lastIndex = tag.contains("lastIndex") ? tag.getInt("lastIndex") : -1;
        SnowMark.Totals.fromTag(tag.getCompound("now"), log.now);
        for (Tag t : tag.getList("past", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            log.past.put(c.getInt("year"), SnowMark.Totals.fromTag(c, new SnowMark.Totals()));
        }
        return log;
    }
}
