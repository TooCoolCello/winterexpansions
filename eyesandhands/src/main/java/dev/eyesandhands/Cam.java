package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The cinematic camera rig (the trailer's): a camera that flies a {@link CamPath} on its own while the player stays
 * where they are and is drawn like any other. {@code mixin.CameraMixin} asks {@link #frame} for the pose at the end of
 * every {@code Camera.setup}, after the host mod's own table camera, so the rig wins while it holds or plays.
 *
 * <p>Time is client ticks since the play started plus the frame's partial tick: the motion is smooth at any frame rate
 * and stays in step with the game's 20 ticks a second. Routes: {@code cam_load}, {@code cam_goto}, {@code cam_play},
 * {@code cam_stop}, {@code cam_status}, {@code hud}, {@code fov}, {@code fps_limit}. Everything here runs on the client
 * thread (the render thread); the routes get there through {@link GameThread}.
 */
public final class Cam {
    private static final int OFF = 0, HOLD = 1, COUNTDOWN = 2, PLAY = 3;

    private static CamPath path;
    private static int mode = OFF;
    private static double holdT, startT, endT, now;
    private static boolean holdLast, ended; // ended: the path's last frame is drawn; the next one lets go
    private static int countdown, ticks;
    private static double[] pose; // this frame's, while the rig has the camera
    private static CompletableFuture<Void> done;
    private static Double fovOverride;
    private static boolean hudHidden;

    // the last play's frames
    private static int frames, over25, over50;
    private static double sumMs, worstMs, worstStep;
    private static long lastNanos, playNanos;
    private static double[] lastPos;

    private static double trackLast = Double.NaN, trackSince; // the ball's angle last frame, continuous over its laps; followed since (path time)
    private static boolean tracked;

    private Cam() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick());
        // after the host mod's own lens (its table cameras set the FOV in this event too)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (ViewportEvent.ComputeFov e) -> {
            if (pose != null && mode != OFF) {
                e.setFOV(pose[6]);
            } else if (fovOverride != null) {
                e.setFOV(fovOverride);
            }
        });
        // the hand belongs to the player's own eyes, not to a camera that has left them
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderHandEvent e) -> {
            if (mode != OFF) {
                e.setCanceled(true);
            }
        });
        // F1 hides the HUD, the hand, the crosshair, the chat and the name tags, but not an open screen (a table's play HUD)
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Render.Pre e) -> {
            if (hudHidden) {
                e.setCanceled(true);
            }
        });
    }

    static void routes(BridgeServer s) {
        s.route("cam_load", Cam::load);
        s.route("cam_goto", Cam::goTo);
        s.route("cam_play", Cam::play);
        s.route("cam_stop", a -> {
            GameThread.client(Cam::stop);
            return status(null);
        });
        s.route("cam_status", a -> status(a.has("wheel") ? BlockPos.containing(Eyes.point(a.get("wheel"))) : null));
        s.route("hud", a -> GameThread.client(() -> {
            Minecraft mc = Minecraft.getInstance();
            hudHidden = a.get("hidden").getAsBoolean();
            mc.options.hideGui = hudHidden;
            if (hudHidden) {
                mc.getToasts().clear();
            }
            JsonObject o = new JsonObject();
            o.addProperty("hidden", hudHidden);
            o.addProperty("still_drawn", "what is part of the world: the casino's tags over tables (seats taken, \"starting in\", totals, results: WorldTag) "
                    + "and seated players' cursor squares on the felt (shoot_hide takes those away), particles; and a toast that arrives later");
            return o;
        }));
        s.route("shoot_hide", a -> GameThread.client(() -> shootHide(a)));
        s.route("fov", a -> GameThread.client(() -> {
            fovOverride = a.has("value") && !a.get("value").isJsonNull() ? a.get("value").getAsDouble() : null;
            JsonObject o = new JsonObject();
            o.addProperty("fov", fovOverride == null ? Minecraft.getInstance().options.fov().get() : fovOverride);
            o.addProperty("override", fovOverride != null);
            return o;
        }));
        s.route("fps_limit", a -> GameThread.client(() -> {
            Minecraft mc = Minecraft.getInstance();
            int limit = Math.max(10, Math.min(260, a.get("value").getAsInt() / 10 * 10)); // the option's own steps; 260 is "unlimited"
            mc.options.framerateLimit().set(limit);
            mc.getWindow().setFramerateLimit(limit);
            JsonObject o = new JsonObject();
            o.addProperty("fps_limit", limit);
            o.addProperty("vsync", mc.options.enableVsync().get());
            return o;
        }));
    }

    // ---- the routes -------------------------------------------------------------------------------------------------------

    /** {@code path}: the path's JSON ({@link CamPath}). Checked here; the camera does not move yet. */
    private static JsonObject load(JsonObject a) {
        if (!a.has("path") || !a.get("path").isJsonObject()) {
            throw new BridgeServer.Refused("path: the path's JSON object ({\"keyframes\": [...]})");
        }
        CamPath p = CamPath.parse(a.getAsJsonObject("path"));
        GameThread.client(() -> {
            stop();
            path = p;
        });
        return status(null);
    }

    /** {@code t}: the camera stands still at this time of the path (for previews and screenshots) until cam_play or cam_stop. */
    private static JsonObject goTo(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        double t = a.get("t").getAsDouble();
        GameThread.client(() -> {
            loaded();
            finish(HOLD, t);
        });
        GameThread.frames(2);
        GameThread.until(100, () -> mc.levelRenderer.hasRenderedAllSections()); // the sections this view needs are built
        GameThread.frames(a.has("settle_frames") ? a.get("settle_frames").getAsInt() : 2);
        return status(null);
    }

    /**
     * {@code start_t}, {@code end_t} (default: the whole path); {@code countdown_ticks} (default 0) with the camera
     * waiting at the start; {@code hold_last} (default false: the camera goes back to the player at the end);
     * {@code wait} (default true): answer when the play has ended, with its frame statistics.
     */
    private static JsonObject play(JsonObject a) {
        CompletableFuture<Void> ended = new CompletableFuture<>();
        double length = GameThread.client(() -> {
            loaded();
            stop();
            startT = a.has("start_t") ? a.get("start_t").getAsDouble() : path.start();
            endT = a.has("end_t") ? a.get("end_t").getAsDouble() : path.end();
            if (!(startT >= path.start() && endT <= path.end() && startT < endT)) {
                throw new BridgeServer.Refused("start_t and end_t: inside " + path.start() + " to " + path.end() + " s, start before end");
            }
            holdLast = a.has("hold_last") && a.get("hold_last").getAsBoolean();
            countdown = Math.max(0, a.has("countdown_ticks") ? a.get("countdown_ticks").getAsInt() : 0);
            holdT = startT;
            trackLast = Double.NaN;
            done = ended;
            mode = COUNTDOWN; // the play starts on a tick, so its time is whole ticks plus the frame's partial tick
            return endT - startT + countdown / 20.0;
        });
        if (!a.has("wait") || a.get("wait").getAsBoolean()) {
            GameThread.await(ended, (long) (length * 3) + 30); // a game below 20 ticks a second takes longer
        }
        return status(null);
    }

    private static void loaded() {
        if (path == null) {
            throw new BridgeServer.Refused("no path is loaded: cam_load first");
        }
    }

    /** The camera back to the player (or, {@code HOLD}, still at {@code t}); a waiting cam_play answers. */
    private static void finish(int next, double t) {
        mode = next;
        holdT = t;
        ended = false;
        trackLast = Double.NaN;
        if (next == OFF) {
            pose = null;
            modStandsDown(false);
        }
        if (done != null) {
            done.complete(null);
            done = null;
        }
    }

    private static void stop() {
        finish(OFF, 0);
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            if (mode != OFF) {
                stop();
            }
        } else if (mode == COUNTDOWN && countdown-- <= 0) {
            mode = PLAY;
            ticks = frames = over25 = over50 = 0;
            sumMs = worstMs = worstStep = 0;
            playNanos = System.nanoTime();
        } else if (mode == PLAY && !mc.isPaused()) {
            ticks++;
        }
    }

    // ---- every frame ------------------------------------------------------------------------------------------------------

    /** For the camera mixin: {x, y, z, yaw, pitch, roll, fov} of this frame, or null when the rig does not have the camera. */
    public static double[] frame(float partial) {
        if (ended) {
            finish(holdLast ? HOLD : OFF, endT);
        }
        if (mode == OFF || path == null) {
            return null;
        }
        modStandsDown(true);
        boolean playing = mode == PLAY;
        now = playing ? Math.min(endT, startT + (ticks + partial) / 20.0) : holdT;
        tracked = false;
        pose = path.at(now, Cam::ballAngle);
        if (playing) {
            long nanos = System.nanoTime();
            if (frames++ > 0) {
                double ms = (nanos - lastNanos) / 1e6;
                sumMs += ms;
                worstMs = Math.max(worstMs, ms);
                over25 += ms > 25 ? 1 : 0;
                over50 += ms > 50 ? 1 : 0;
                worstStep = Math.max(worstStep, CamPath.dist(pose, lastPos));
            }
            lastNanos = nanos;
            lastPos = pose;
            if (now >= endT) {
                playNanos = nanos - playNanos;
                ended = true;
            }
        }
        return pose;
    }

    private static JsonObject status(BlockPos wheel) {
        return GameThread.client(() -> {
            JsonObject o = new JsonObject();
            o.addProperty("loaded", path != null);
            o.addProperty("mode", new String[] {"off", "hold", "countdown", "playing"}[mode]);
            o.addProperty("playing", mode == PLAY || mode == COUNTDOWN);
            if (path != null) {
                o.addProperty("start", path.start());
                o.addProperty("duration", path.end() - path.start());
                o.addProperty("keyframes", path.keyframes());
                double[] b = path.bounds();
                JsonArray box = new JsonArray();
                for (double v : b) {
                    box.add(Eyes.round(v));
                }
                o.add("bounds", box);
            }
            if (mode != OFF && pose != null) {
                o.addProperty("t", Math.round(now * 1000) / 1000.0);
                JsonArray p = new JsonArray();
                for (double v : pose) {
                    p.add(Eyes.round(v));
                }
                o.add("pose", p); // x, y, z, yaw, pitch, roll, fov
                o.addProperty("tracking_ball", tracked);
            }
            if (frames > 1) {
                JsonObject f = new JsonObject();
                f.addProperty("frames", frames);
                f.addProperty("ticks", ticks);
                f.addProperty("avg_ms", Eyes.round(sumMs / (frames - 1)));
                f.addProperty("worst_ms", Eyes.round(worstMs));
                f.addProperty("over_25ms", over25);
                f.addProperty("over_50ms", over50);
                f.addProperty("worst_step_blocks", Math.round(worstStep * 10000) / 10000.0);
                if (mode != PLAY || ended) {
                    f.addProperty("wall_s", Eyes.round(playNanos / 1e9)); // against the path's seconds played: was the game at 20 ticks a second
                }
                o.add("play", f);
            }
            o.addProperty("hud_hidden", hudHidden);
            if (fovOverride != null) {
                o.addProperty("fov_override", fovOverride);
            }
            if (wheel != null) {
                o.add("ball", ballInfo(wheel));
            }
            return o;
        });
    }

    // ---- the host mod's tags and cursor squares, for a shot -------------------------------------------------------------------

    /**
     * {@code status}, {@code tags}, {@code cursors} (each true: hidden; left out: as it is): what the host mod draws in
     * the world over its tables, which F1 leaves. Its dev switch ({@code client.dev.Shoot.hide}, bits 1, 2 and 4, read
     * only in a dev run with {@code -Dletsgogambling.shoot=true}) is set by reflection. Another mod: refused.
     */
    private static JsonObject shootHide(JsonObject a) {
        // bit i of Shoot.hide; "effects" is the one bit that keeps (EFFECTS_KEPT, D395): its true (hidden with the HUD) clears it
        String[] names = {"status", "tags", "cursors", "effects", "zones"};
        try {
            Class<?> shoot = Class.forName("com.letsgogambling.client.dev.Shoot");
            java.lang.reflect.Field hide = shoot.getField("hide");
            int bits = hide.getInt(null);
            for (int i = 0; i < names.length; i++) {
                if (a.has(names[i])) {
                    bits = a.get(names[i]).getAsBoolean() != (i == 3) ? bits | 1 << i : bits & ~(1 << i);
                }
            }
            hide.setInt(null, bits);
            JsonObject o = new JsonObject();
            boolean any = false;
            for (int i = 0; i < names.length; i++) {
                boolean set = (boolean) shoot.getMethod("hides", int.class).invoke(null, 1 << i);
                any |= set;
                o.addProperty(names[i], set != (i == 3));
            }
            if (bits != 0 && !any) {
                throw new BridgeServer.Refused("the mod's switch is off: this game was not started with -Dletsgogambling.shoot=true");
            }
            return o;
        } catch (ReflectiveOperationException e) {
            throw new BridgeServer.Refused("the host mod has no shoot switch (client.dev.Shoot): " + e);
        }
    }

    // ---- the host mod's play view stands down ------------------------------------------------------------------------------

    private static java.lang.reflect.Field devCam;
    private static Object standIn;

    /**
     * While you sit at a table the mod draws for its play view: your own body faded or gone, the others at your table and
     * its dealer hidden. Its scripted-camera switch ({@code AutoTest.devCam}, a public field its QA scripts set) turns
     * all of that off, so the seated player is drawn like any other. Set while the rig has the camera, by reflection;
     * the shot it holds is never seen (the rig places the camera and the lens after the mod). Another mod: nothing.
     */
    private static void modStandsDown(boolean on) {
        if (on == (standIn != null && devCam != null) || on && standIn == Boolean.FALSE) {
            return;
        }
        try {
            if (on) {
                devCam = Class.forName("com.letsgogambling.client.dev.AutoTest").getField("devCam");
                if (devCam.get(null) == null) {
                    standIn = Class.forName("com.letsgogambling.client.play.Shot").getConstructor(Vec3.class, Vec3.class, float.class, float.class)
                            .newInstance(Vec3.ZERO, new Vec3(0, 0, 1), 70f, 0f);
                    devCam.set(null, standIn);
                }
            } else {
                if (devCam.get(null) == standIn) {
                    devCam.set(null, null);
                }
                standIn = null;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            standIn = Boolean.FALSE; // not this mod, or its switch has gone: once is enough
        }
    }

    // ---- the roulette ball: read from the host mod's own client code, by reflection (the bridge compiles without the mod) ----

    private static Method ballMethod, rotorMethod, centreMethod, clockMethod;
    private static boolean ballWarned;

    /**
     * The wheel's centre and its ball in the world, {cx, cy, cz, bx, by, bz}, at this frame's animation time: what the
     * mod's {@code RouletteRenderer} draws (the table's block entity within 3 blocks of {@code at}; its {@code ball},
     * {@code rotor} and {@code wheelCentre}, the frame clock {@code AnimClock.now}). Without a ball its three are NaN; null: no
     * roulette table there.
     */
    private static double[] ball(BlockPos at) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        try {
            for (BlockPos p : BlockPos.withinManhattan(at, 3, 2, 3)) {
                BlockEntity be = mc.level.getBlockEntity(p);
                if (be == null || !be.getClass().getName().equals("com.letsgogambling.block.TableBlockEntity")) {
                    continue;
                }
                Object game = be.getClass().getField("game").get(be);
                if (!game.getClass().getName().equals("com.letsgogambling.game.RouletteGame")) {
                    continue;
                }
                Object spec = be.getClass().getMethod("spec").invoke(be), frame = be.getClass().getMethod("frame").invoke(be);
                if (ballMethod == null) {
                    Class<?> renderer = Class.forName("com.letsgogambling.client.render.RouletteRenderer");
                    rotorMethod = renderer.getMethod("rotor", game.getClass(), double.class);
                    centreMethod = renderer.getMethod("wheelCentre", spec.getClass());
                    clockMethod = Class.forName("com.letsgogambling.client.anim.AnimClock").getMethod("now");
                    ballMethod = renderer.getMethod("ball", spec.getClass(), game.getClass(), double.class, double.class, double[].class);
                }
                double time = (double) clockMethod.invoke(null);
                double[] c = (double[]) centreMethod.invoke(null, spec), b = new double[3];
                if (!(boolean) ballMethod.invoke(null, spec, game, time, rotorMethod.invoke(null, game, time), b)) {
                    b[0] = Double.NaN;
                }
                Method toWorld = frame.getClass().getMethod("toWorld", double.class, double.class, double.class);
                Vec3 centre = (Vec3) toWorld.invoke(frame, c[0], c[1], c[2]), ballAt = (Vec3) toWorld.invoke(frame, c[0] + b[0], c[1] + b[1], c[2] + b[2]);
                return new double[] {centre.x, centre.y, centre.z, ballAt.x, ballAt.y, ballAt.z};
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!ballWarned) {
                ballWarned = true;
                EyesAndHands.LOG.warn("[eyes] the roulette ball cannot be read (the mod's renderer changed?)", e);
            }
        }
        return null;
    }

    /**
     * {@link CamPath.Tracker}: where the ball is round its wheel as an orbit angle, continuous from frame to frame (first
     * the turn nearest the keyframed angle), blended in from the moment it is there. A still (cam_goto) stands on the ball at once.
     */
    private static double ballAngle(double[] wheel, double key, double blend) {
        double[] b = ball(BlockPos.containing(wheel[0], wheel[1], wheel[2]));
        if (b == null || Double.isNaN(b[3])) {
            return Double.NaN;
        }
        if (Double.isNaN(trackLast)) {
            trackLast = key;
            trackSince = now;
        }
        tracked = true;
        trackLast += CamPath.wrap(Math.toDegrees(Math.atan2(-(b[3] - b[0]), b[5] - b[2])) - trackLast);
        return CamPath.blendIn(key, trackLast, now - trackSince, mode == PLAY ? blend : 0);
    }

    private static JsonObject ballInfo(BlockPos wheel) {
        JsonObject o = new JsonObject();
        double[] b = ball(wheel);
        o.addProperty("wheel", b != null);
        if (b != null) {
            o.add("centre", Eyes.vec(new Vec3(b[0], b[1], b[2]))); // an orbit's centre
        }
        o.addProperty("found", b != null && !Double.isNaN(b[3]));
        if (b != null && !Double.isNaN(b[3])) {
            o.add("pos", Eyes.vec(new Vec3(b[3], b[4], b[5])));
            o.addProperty("angle", Eyes.round(Math.toDegrees(Math.atan2(-(b[3] - b[0]), b[5] - b[2])))); // as an orbit's angle
            o.addProperty("radius", Eyes.round(Math.hypot(b[3] - b[0], b[5] - b[2])));
        }
        return o;
    }
}
