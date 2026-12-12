package com.winterexpansions.snow;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;

/**
 * A chunk's "brought up to date" mark (D3): the weather log's year and totals the last time its snow was updated. The
 * next update applies only the difference between that and the log now. Stored with the chunk (a NeoForge
 * attachment), so it is saved together with the snow it describes.
 */
public record SnowMark(int year, Totals totals) {
    /** Per snow-year sub-season: expected layers fallen on an open column, expected melt hits on a warm one. */
    public record Totals(double[] snow, double[] melt) {
        public Totals copy() {
            return new Totals(snow.clone(), melt.clone());
        }

        public boolean sameAs(Totals o) {
            return Arrays.equals(snow, o.snow) && Arrays.equals(melt, o.melt);
        }

        CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.put("snow", doubles(snow));
            t.put("melt", doubles(melt));
            return t;
        }

        static Totals fromTag(CompoundTag t, Totals into) {
            readDoubles(t.getList("snow", net.minecraft.nbt.Tag.TAG_DOUBLE), into.snow);
            readDoubles(t.getList("melt", net.minecraft.nbt.Tag.TAG_DOUBLE), into.melt);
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

    public static final Totals EMPTY = new Totals(new double[12], new double[12]);

    private static final Codec<double[]> TWELVE = Codec.DOUBLE.listOf().xmap(
        l -> {
            double[] a = new double[12];
            for (int i = 0; i < a.length && i < l.size(); i++) a[i] = l.get(i);
            return a;
        },
        a -> Arrays.stream(a).boxed().toList());

    public static final Codec<SnowMark> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.INT.fieldOf("year").forGetter(SnowMark::year),
        TWELVE.fieldOf("snow").forGetter(m -> m.totals.snow),
        TWELVE.fieldOf("melt").forGetter(m -> m.totals.melt)
    ).apply(i, (year, snow, melt) -> new SnowMark(year, new Totals(snow, melt))));
}
