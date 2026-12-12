package com.winterexpansions.snow;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;

/**
 * A chunk's "brought up to date" mark (D3): the weather log's year and totals the last time its snow and ice were
 * updated. The next update applies only the difference between that and the log now. Stored with the chunk (a NeoForge
 * attachment), so it is saved together with the snow it describes.
 *
 * @param iced one bit per column (index {@code lx * 16 + lz}): lake ice this mod froze there (D4). Only these columns
 *             are ever thawed or restaged; player and worldgen ice are left alone.
 */
public record SnowMark(int year, Totals totals, long[] iced) {
    public SnowMark(int year, Totals totals) {
        this(year, totals, new long[4]);
    }

    /**
     * Per snow-year sub-season: expected layers fallen on an open column, expected melt hits on a warm one, and the
     * ticks that passed (lake ice grows and thaws with time, D4).
     */
    public record Totals(double[] snow, double[] melt, double[] ticks) {
        public Totals() {
            this(new double[12], new double[12], new double[12]);
        }

        public Totals copy() {
            return new Totals(snow.clone(), melt.clone(), ticks.clone());
        }

        /** Same snow and melt (ticks aside: they move every tick, and only ice reads them). */
        public boolean sameSnow(Totals o) {
            return Arrays.equals(snow, o.snow) && Arrays.equals(melt, o.melt);
        }

        CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.put("snow", doubles(snow));
            t.put("melt", doubles(melt));
            t.put("ticks", doubles(ticks));
            return t;
        }

        static Totals fromTag(CompoundTag t, Totals into) {
            readDoubles(t.getList("snow", net.minecraft.nbt.Tag.TAG_DOUBLE), into.snow);
            readDoubles(t.getList("melt", net.minecraft.nbt.Tag.TAG_DOUBLE), into.melt);
            readDoubles(t.getList("ticks", net.minecraft.nbt.Tag.TAG_DOUBLE), into.ticks);
            return into;
        }

        private static net.minecraft.nbt.ListTag doubles(double[] a) {
            var list = new net.minecraft.nbt.ListTag();
            for (double d : a) list.add(net.minecraft.nbt.DoubleTag.valueOf(d));
            return list;
        }

        private static void readDoubles(net.minecraft.nbt.ListTag list, double[] into) {
            for (int i = 0; i < into.length && i < list.size(); i++) into[i] = list.getDouble(i);
        }
    }

    public static final Totals EMPTY = new Totals();

    public static boolean isIced(long[] iced, int lx, int lz) {
        int i = lx * 16 + lz;
        return (iced[i >> 6] & 1L << i) != 0;
    }

    public static void setIced(long[] iced, int lx, int lz, boolean on) {
        int i = lx * 16 + lz;
        if (on) iced[i >> 6] |= 1L << i;
        else iced[i >> 6] &= ~(1L << i);
    }

    private static final Codec<double[]> TWELVE = Codec.DOUBLE.listOf().xmap(
        l -> {
            double[] a = new double[12];
            for (int i = 0; i < a.length && i < l.size(); i++) a[i] = l.get(i);
            return a;
        },
        a -> Arrays.stream(a).boxed().toList());

    private static final Codec<long[]> BITS = Codec.LONG.listOf().xmap(
        l -> {
            long[] a = new long[4];
            for (int i = 0; i < a.length && i < l.size(); i++) a[i] = l.get(i);
            return a;
        },
        a -> Arrays.stream(a).boxed().toList());

    public static final Codec<SnowMark> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.INT.fieldOf("year").forGetter(SnowMark::year),
        TWELVE.fieldOf("snow").forGetter(m -> m.totals.snow),
        TWELVE.fieldOf("melt").forGetter(m -> m.totals.melt),
        TWELVE.optionalFieldOf("ticks", new double[12]).forGetter(m -> m.totals.ticks),
        BITS.optionalFieldOf("iced", new long[4]).forGetter(SnowMark::iced)
    ).apply(i, (year, snow, melt, ticks, iced) -> new SnowMark(year, new Totals(snow, melt, ticks), iced)));
}
