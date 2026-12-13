package com.winterexpansions.perf;

import com.google.gson.Gson;
import com.winterexpansions.WinterExpansions;
import com.winterexpansions.core.SnowConfig;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sereneseasons.api.season.Season;
import sereneseasons.init.ModConfig;
import sereneseasons.season.SeasonHandler;
import sereneseasons.season.SeasonSavedData;
import sereneseasons.season.SeasonTime;

/**
 * Dev-only perf run (never in the release jar): a dedicated server with no players, driven by a scenario file, that
 * times our snow against what it replaces (vanilla precipitation snow, Serene Seasons' melt) and Snow Real Magic, all
 * in one run over the same force-loaded chunks. No input reaches the game: it reads the scenario, runs, writes
 * {@code perf-results.txt} in the run folder and halts the server.
 *
 * <p>With no player near, the game itself runs neither vanilla's precipitation nor Serene Seasons' melt, so this
 * harness calls both at their real rates, once per tick per chunk, and times each. Ours runs as it always does (its
 * rotation needs no player) and is timed by {@code mixin.SnowUpdaterTimerMixin}. Each tick the other systems run in a
 * rotating order, so the A and B numbers come from the same ticks.
 */
@Mod("winterexpansions_perf")
public final class PerfMod {
    static final Logger LOG = LoggerFactory.getLogger("winterexpansions_perf");

    /** The scenario file's fields; see neoforge/src/perf/scenario.json. */
    static final class Scenario {
        int radius = 10;            // force-loaded square of (2r+1)^2 chunks around 0,0
        int warmupTicks = 200;      // per season, not recorded
        int ticks = 1200;           // per season, recorded
        String[] seasons = {"MID_WINTER", "MID_SPRING"};
        int catchUpRadius = 5;      // per season, a fresh square far away is loaded and our catch-up timed
        int loadTimeoutSeconds = 300;
        boolean iceAB = false;      // lake ice A/B: chunks with an odd x + z skip the ice step (so "ours" is no longer as in play)
    }

    private enum Phase { LOAD, WARMUP, MEASURE, CATCH_UP, DONE }

    // Ours is timed by the mixin; these are filled while recording is on.
    public static boolean recording;
    public static final List<Long> oursTick = new ArrayList<>();
    public static boolean recordingLoads;
    public static final List<Long> oursLoad = new ArrayList<>();
    // Lake ice A/B in one run (scenario iceAB): chunks with an odd x + z skip the ice step; each chunk update is timed by its half.
    public static boolean iceAB;
    public static final List<Long> updateIce = new ArrayList<>(), updateNoIce = new ArrayList<>();
    public static long iceColumns, columns; // in the ice half: columns with water shallow enough to freeze, of all looked at
    // -PperfSplit (SnowUpdaterSplitMixin): nanoseconds and calls of each timed call inside the rotation's chunk updates.
    private static final Map<String, long[]> SPLIT = new LinkedHashMap<>();

    public static void split(String name, long start) {
        if (!recording) return;
        long[] v = SPLIT.computeIfAbsent(name, k -> new long[3]);
        long t = System.nanoTime() - start;
        v[0] += t;
        v[1]++;
        v[2] = Math.max(v[2], t);
    }

    // -PperfSplit: a watchdog logs the server thread's stack once when one SnowUpdater.tick runs past 5 ms, and the GC
    // time spent inside that tick, to tell our own code from a collector pause.
    private static volatile long slowStart;
    private static volatile Thread slowThread;
    private static long slowGc;

    private static long gcMillis() {
        long t = 0;
        for (var gc : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) t += Math.max(0, gc.getCollectionTime());
        return t;
    }

    public static void slowHead() {
        if (slowThread == null) {
            Thread server = Thread.currentThread();
            slowThread = server;
            Thread dog = new Thread(() -> {
                long seen = 0;
                while (true) {
                    try { Thread.sleep(1); } catch (InterruptedException e) { return; }
                    long s = slowStart;
                    if (s != 0 && s != seen && System.nanoTime() - s > 5_000_000L) {
                        seen = s;
                        StringBuilder b = new StringBuilder("slow SnowUpdater.tick, server thread now:");
                        for (StackTraceElement e : server.getStackTrace()) b.append("\n    at ").append(e);
                        LOG.warn(b.toString());
                    }
                }
            }, "winterexpansions_perf watchdog");
            dog.setDaemon(true);
            dog.start();
        }
        slowGc = gcMillis();
        slowStart = System.nanoTime();
    }

    public static void slowReturn() {
        long t = System.nanoTime() - slowStart;
        slowStart = 0;
        if (t > 5_000_000L) LOG.warn("slow SnowUpdater.tick: {} ms, GC inside it {} ms, recording {}", t / 1_000_000, gcMillis() - slowGc, recording);
    }

    private Scenario sc;
    private Phase phase = Phase.LOAD;
    private int season, ticksLeft, tick;
    private long phaseStart;
    private List<ChunkPos> area = List.of(), catchUp = List.of();
    private final Map<String, List<Long>> samples = new LinkedHashMap<>();
    private final StringBuilder report = new StringBuilder();

    private Field srmForceVanilla; // snownee.snow.SnowCommonConfig.forceVanillaIceSnowLogic, null without SRM
    private Method meltInChunk;    // sereneseasons.season.RandomUpdateHandler.meltInChunk (private static)

    public PerfMod() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> start(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> tick(e.getServer()));
        // Kiwi or SRM leaves non-daemon thread pools behind, so the JVM outlives the saved, stopped server. Exit from a
        // daemon thread once the server thread is gone (System.exit on the server thread would wait on itself).
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> {
            Thread t = new Thread(() -> {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ignored) {
                }
                System.exit(0);
            }, "winterexpansions_perf exit");
            t.setDaemon(true);
            t.start();
        });
    }

    private void start(MinecraftServer server) {
        try {
            Path file = Path.of(System.getProperty("winterexpansions.perf.scenario", "perf-scenario.json"));
            sc = new Gson().fromJson(Files.readString(file), Scenario.class);
            iceAB = sc.iceAB;
            meltInChunk = Class.forName("sereneseasons.season.RandomUpdateHandler")
                .getDeclaredMethod("meltInChunk", ChunkMap.class, LevelChunk.class, float.class);
            meltInChunk.setAccessible(true);
            try {
                srmForceVanilla = Class.forName("snownee.snow.SnowCommonConfig").getField("forceVanillaIceSnowLogic");
            } catch (ClassNotFoundException e) {
                LOG.warn("Snow Real Magic is not loaded: its column stays empty");
            }
        } catch (Exception e) {
            fail(server, "setup: " + e);
            return;
        }
        ServerLevel level = server.overworld();
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server); // freezes the Serene Seasons clock
        area = square(0, sc.radius);
        area.forEach(p -> level.setChunkForced(p.x, p.z, true));
        report.append(String.format(Locale.ROOT, "Winter Expansions perf run, %d chunks, randomTickSpeed %d, SRM %s%n",
            area.size(), level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING), srmForceVanilla != null ? "loaded" : "absent"));
        phaseStart = System.nanoTime();
        LOG.info("perf: loading {} chunks", area.size());
    }

    private static List<ChunkPos> square(int centreX, int r) {
        List<ChunkPos> out = new ArrayList<>();
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) out.add(new ChunkPos(centreX + x, z));
        return out;
    }

    private void tick(MinecraftServer server) {
        if (sc == null || phase == Phase.DONE) return;
        ServerLevel level = server.overworld();
        if (!level.isRaining()) level.setWeatherParameters(0, 1_000_000, true, false); // Serene Seasons may stop it
        switch (phase) {
            case LOAD -> {
                if (loaded(level, area)) nextSeason(server, level);
                else timeout(server, "loading the area");
            }
            case WARMUP, MEASURE -> {
                runOthers(level, phase == Phase.MEASURE);
                if (--ticksLeft > 0) return;
                if (phase == Phase.WARMUP) {
                    phase = Phase.MEASURE;
                    ticksLeft = sc.ticks;
                    recording = true;
                    samples.clear();
                    oursTick.clear();
                    clearIce();
                    return;
                }
                recording = false;
                writeSeason(level);
                // a far square nobody loaded yet: its chunks have no mark, so each catches up the year so far on load
                catchUp = square(4096 * (season + 1), sc.catchUpRadius);
                oursLoad.clear();
                clearIce();
                recordingLoads = true;
                catchUp.forEach(p -> level.setChunkForced(p.x, p.z, true));
                phase = Phase.CATCH_UP;
                phaseStart = System.nanoTime();
            }
            case CATCH_UP -> {
                if (!loaded(level, catchUp)) {
                    timeout(server, "loading the catch-up square");
                    return;
                }
                recordingLoads = false;
                line("ours, catch-up on load (per chunk)", oursLoad);
                writeIce();
                catchUp.forEach(p -> level.setChunkForced(p.x, p.z, false));
                season++;
                nextSeason(server, level);
            }
            default -> {}
        }
    }

    private static boolean loaded(ServerLevel level, List<ChunkPos> chunks) {
        for (ChunkPos p : chunks) if (level.getChunkSource().getChunkNow(p.x, p.z) == null) return false;
        return true;
    }

    private void timeout(MinecraftServer server, String what) {
        if (System.nanoTime() - phaseStart > sc.loadTimeoutSeconds * 1_000_000_000L) fail(server, "timed out " + what);
    }

    private void nextSeason(MinecraftServer server, ServerLevel level) {
        if (season >= sc.seasons.length) {
            finish(server);
            return;
        }
        Season.SubSeason sub = Season.SubSeason.valueOf(sc.seasons[season]);
        SeasonSavedData data = SeasonHandler.getSeasonSavedData(level);
        data.seasonCycleTicks = SeasonTime.ZERO.getSubSeasonDuration() * sub.ordinal(); // what /season set does
        data.setDirty();
        SeasonHandler.sendSeasonUpdate(level);
        report.append(String.format(Locale.ROOT, "%n%s, %d ticks (after %d warm-up), microseconds per tick%n",
            sub, sc.ticks, sc.warmupTicks));
        phase = Phase.WARMUP;
        ticksLeft = sc.warmupTicks;
        LOG.info("perf: {} begins", sub);
    }

    /** Vanilla precipitation, Snow Real Magic and Serene Seasons' melt, each over every chunk, in a rotating order. */
    private void runOthers(ServerLevel level, boolean record) {
        SnowConfig cfg = WinterExpansions.config();
        int speed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        Season.SubSeason sub = sereneseasons.api.season.SeasonHelper.getSeasonState(level).getSubSeason();
        float meltChance = ModConfig.seasons.getSeasonProperties(sub).meltChance() / 100.0F;
        int meltRolls = ModConfig.seasons.getSeasonProperties(sub).meltRolls();
        ChunkMap chunkMap = level.getChunkSource().chunkMap;
        List<LevelChunk> chunks = new ArrayList<>(area.size());
        for (ChunkPos p : area) chunks.add(level.getChunkSource().getChunkNow(p.x, p.z));
        tick++;
        for (int k = 0; k < 3; k++) {
            switch ((tick + k) % 3) {
                case 0 -> { // vanilla: SRM steps aside, our mixin lets vanilla snow through
                    boolean was = cfg.replaceVanillaSnow;
                    cfg.replaceVanillaSnow = false;
                    setSrmVanilla(true);
                    long t = System.nanoTime();
                    precipitation(level, chunks, speed);
                    sample(record, "vanilla precipitation", System.nanoTime() - t);
                    setSrmVanilla(false);
                    cfg.replaceVanillaSnow = was;
                }
                case 1 -> { // SRM as installed: its handler, and vanilla's (with ours replacing its snow) where SRM passes
                    if (srmForceVanilla == null) continue;
                    long t = System.nanoTime();
                    precipitation(level, chunks, speed);
                    sample(record, "Snow Real Magic precipitation", System.nanoTime() - t);
                }
                default -> { // Serene Seasons' melt, its pile removal let through
                    boolean was = cfg.replaceSereneSeasonsMelt;
                    cfg.replaceSereneSeasonsMelt = false;
                    long t = System.nanoTime();
                    try {
                        for (LevelChunk c : chunks) for (int i = 0; i < meltRolls; i++) meltInChunk.invoke(null, chunkMap, c, meltChance);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                    sample(record, "Serene Seasons melt", System.nanoTime() - t);
                    cfg.replaceSereneSeasonsMelt = was;
                }
            }
        }
    }

    /** ServerLevel.tickChunk's "iceandsnow" step, for every chunk. */
    private static void precipitation(ServerLevel level, List<LevelChunk> chunks, int speed) {
        for (LevelChunk c : chunks) {
            ChunkPos p = c.getPos();
            for (int i = 0; i < speed; i++) {
                if (level.random.nextInt(48) == 0) level.tickPrecipitation(level.getBlockRandomPos(p.getMinBlockX(), 0, p.getMinBlockZ(), 15));
            }
        }
    }

    private void setSrmVanilla(boolean on) {
        if (srmForceVanilla == null) return;
        try {
            srmForceVanilla.setBoolean(null, on);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private void sample(boolean record, String system, long nanos) {
        if (record) samples.computeIfAbsent(system, k -> new ArrayList<>()).add(nanos);
    }

    private void writeSeason(ServerLevel level) {
        line("ours (rotation + weather log)", oursTick);
        samples.forEach(this::line);
        writeIce();
        long[] whole = SPLIT.get("update (whole)");
        if (whole == null) return;
        report.append(String.format(Locale.ROOT, "  inside one chunk update (%d updates, timer cost included):%n", whole[1]));
        SPLIT.forEach((name, v) -> report.append(String.format(Locale.ROOT, "    %-30s %7.1f us  %6.1f calls  %6.0f ns a call  max %9.1f us%n",
            name, v[0] / 1000.0 / whole[1], v[1] / (double) whole[1], v[0] / (double) v[1], v[2] / 1000.0)));
    }

    private static void clearIce() {
        SPLIT.clear();
        updateIce.clear();
        updateNoIce.clear();
        iceColumns = columns = 0;
    }

    private void writeIce() {
        if (!iceAB) return;
        line("  one chunk update, lake ice on", updateIce);
        line("  one chunk update, lake ice off", updateNoIce);
        report.append(String.format(Locale.ROOT, "    freezable water columns in the ice half: %d of %d%n", iceColumns, columns));
    }

    private void line(String name, List<Long> nanos) {
        if (nanos.isEmpty()) {
            report.append(String.format(Locale.ROOT, "  %-36s no samples%n", name));
            return;
        }
        long[] v = nanos.stream().mapToLong(Long::longValue).sorted().toArray();
        double mean = Arrays.stream(v).average().orElse(0) / 1000.0;
        report.append(String.format(Locale.ROOT, "  %-36s n=%-5d mean %8.1f  p50 %8.1f  p95 %8.1f  max %9.1f%n", name, v.length,
            mean, v[v.length / 2] / 1000.0, v[(int) (v.length * 0.95)] / 1000.0, v[v.length - 1] / 1000.0));
    }

    private void finish(MinecraftServer server) {
        phase = Phase.DONE;
        write(report.toString());
        LOG.info("perf: done\n{}", report);
        server.halt(false);
    }

    private void fail(MinecraftServer server, String why) {
        phase = Phase.DONE;
        write(report + "\nFAILED: " + why + "\n");
        LOG.error("perf: FAILED: {}", why);
        server.halt(false);
    }

    private static void write(String text) {
        try {
            Files.writeString(Path.of("perf-results.txt"), text);
        } catch (IOException e) {
            LOG.error("perf: could not write perf-results.txt", e);
        }
    }
}
