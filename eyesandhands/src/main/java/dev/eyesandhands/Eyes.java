package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Phase 1, seeing: status, screenshots (phase 5: frame sequences on one sheet), the camera, commands, a resource reload, a clean stop. */
final class Eyes {
    private static final AtomicInteger SHOTS = new AtomicInteger();

    private Eyes() {
    }

    static void routes(BridgeServer s) {
        s.route("status", a -> status());
        s.route("screenshot", Eyes::screenshot);
        s.route("screenshot_sequence", Eyes::sequence);
        s.route("camera_set", a -> {
            if (!place(a)) {
                throw new BridgeServer.Refused("give orbit, pos, look_at, or yaw and pitch");
            }
            GameThread.frames(2);
            return status();
        });
        s.route("command", Eyes::command);
        s.route("reload_resources", a -> reload());
        s.route("stop", a -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(mc::stop);
            return null;
        });
    }

    static JsonObject status() {
        return GameThread.client(() -> {
            Minecraft mc = Minecraft.getInstance();
            JsonObject o = new JsonObject();
            boolean inWorld = mc.player != null && mc.level != null;
            o.addProperty("ready", inWorld && mc.getOverlay() == null && TestWorld.settled());
            if (inWorld) {
                var server = mc.getSingleplayerServer();
                if (server != null) {
                    o.addProperty("world", server.getWorldData().getLevelName());
                } else if (mc.getCurrentServer() != null) {
                    o.addProperty("server", mc.getCurrentServer().ip); // a multiplayer session's member (D376)
                }
                o.addProperty("player", mc.player.getGameProfile().getName());
                o.addProperty("dimension", mc.level.dimension().location().toString());
                o.add("pos", vec(mc.player.position()));
                o.add("eye", vec(mc.player.getEyePosition()));
                o.addProperty("yaw", round(Mth.wrapDegrees(mc.player.getYRot())));
                o.addProperty("pitch", round(mc.player.getXRot()));
            }
            o.add("screen", mc.screen == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(mc.screen.getClass().getName()));
            var w = mc.getWindow();
            o.add("gui", ints(w.getGuiScaledWidth(), w.getGuiScaledHeight()));
            o.addProperty("guiScale", w.getGuiScale());
            o.add("window", ints(w.getWidth(), w.getHeight()));
            o.addProperty("focused", focused(mc));
            o.addProperty("paused", mc.isPaused());
            o.addProperty("fps", mc.getFps());
            return o;
        });
    }

    // ---- the camera: the player, flying, put where the eye should be ---------------------------------------------------

    /**
     * Moves the player so that their eye is where the arguments say. One of: {@code orbit} ({@code target} [x, y, z] or
     * {@code block} [x, y, z] for its centre, {@code distance}, {@code yaw}, {@code pitch}: the eye {@code distance} back
     * from the target along that view direction); {@code pos} (the eye) with {@code look_at} or {@code yaw}/{@code pitch};
     * {@code look_at} or {@code yaw}/{@code pitch} alone (turn in place). Minecraft's angles: yaw 0 looks south (+z), 90
     * west, 180 north, -90 east; pitch 90 looks straight down. Returns false when the arguments name no camera.
     */
    static boolean place(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        if (!a.has("orbit") && !a.has("pos") && !a.has("look_at") && !a.has("yaw") && !a.has("pitch")) {
            return false;
        }
        if (mc.player == null) {
            throw new BridgeServer.Refused("no world is loaded");
        }
        Vec3 nowEye = GameThread.client(() -> mc.player.getEyePosition());
        float nowYaw = mc.player.getYRot(), nowPitch = mc.player.getXRot();
        Vec3 eye;
        float yaw, pitch;
        if (a.has("orbit")) {
            JsonObject o = a.getAsJsonObject("orbit");
            Vec3 target = o.has("block") ? point(o.get("block")).add(0.5, 0.5, 0.5) : point(o.get("target"));
            yaw = o.has("yaw") ? o.get("yaw").getAsFloat() : 180;
            pitch = o.has("pitch") ? o.get("pitch").getAsFloat() : 30;
            double d = o.has("distance") ? o.get("distance").getAsDouble() : 5;
            eye = target.subtract(Vec3.directionFromRotation(pitch, yaw).scale(d));
        } else {
            eye = a.has("pos") ? point(a.get("pos")) : nowEye;
            if (a.has("look_at")) {
                float[] angles = angles(eye, point(a.get("look_at")), nowYaw);
                yaw = angles[0];
                pitch = angles[1];
            } else {
                yaw = a.has("yaw") ? a.get("yaw").getAsFloat() : nowYaw;
                pitch = a.has("pitch") ? a.get("pitch").getAsFloat() : nowPitch;
            }
        }
        moveEye(eye, yaw, pitch);
        return true;
    }

    /** Yaw and pitch that look from {@code eye} at {@code target}; straight up or down keeps {@code yawNow}. */
    static float[] angles(Vec3 eye, Vec3 target, float yawNow) {
        Vec3 to = target.subtract(eye);
        double flat = Math.hypot(to.x, to.z);
        return new float[] {flat < 1e-4 ? yawNow : (float) Math.toDegrees(Math.atan2(-to.x, to.z)), (float) -Math.toDegrees(Math.atan2(to.y, flat))};
    }

    /** The player, flying, with their eye at {@code eye} looking along yaw and pitch; back when the client is there and the view is built. */
    static void moveEye(Vec3 eye, float yaw, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        float fy = yaw, fp = Mth.clamp(pitch, -90, 90);
        Vec3 at = eye;
        ServerSide.teleport(at.subtract(0, mc.player.getEyeHeight(), 0), fy, fp);
        // the teleport reaches the client a tick or two later; then the sections in view are built
        GameThread.until(40, () -> mc.player != null && mc.player.getEyePosition().distanceToSqr(at) < 0.01);
        GameThread.until(100, () -> mc.levelRenderer.hasRenderedAllSections());
    }

    // ---- screenshots ----------------------------------------------------------------------------------------------------

    /**
     * {@code name}; the camera arguments of {@link #place}; {@code hide_hud}; {@code width} of the picture (default 960,
     * 0 = the window's own pixels; never more than the source has); {@code crop} [x, y, w, h] in GUI pixels;
     * {@code settle_frames} whole frames to wait first. Taken at the end of a frame, after the GUI.
     */
    private static JsonObject screenshot(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        boolean moved = place(a);
        boolean hide = a.has("hide_hud") && a.get("hide_hud").getAsBoolean();
        Boolean was = hide ? GameThread.client(() -> {
            boolean before = mc.options.hideGui;
            mc.options.hideGui = true;
            return before;
        }) : null;
        try {
            int settle = a.has("settle_frames") ? a.get("settle_frames").getAsInt() : moved ? 5 : 2;
            return GameThread.frameEnd(settle, () -> capture(mc, a));
        } finally {
            if (was != null) {
                GameThread.client(() -> mc.options.hideGui = was);
            }
        }
    }

    private static Path shotFile(JsonObject a, String prefix) {
        String name = a.has("name") ? a.get("name").getAsString().replaceAll("[^A-Za-z0-9_.-]", "_") : prefix + SHOTS.incrementAndGet();
        return EyesAndHands.gameDir().resolve("eyes/shots").resolve(name + ".png");
    }

    /**
     * This frame's picture, cut to {@code crop} and scaled to {@code width} (default {@code defaultWidth}; 0: the source's
     * own pixels; never more than the source has). {@code source} gets the part taken, in window pixels: x, y, w, h. The
     * caller closes the image. Render thread, at the end of a frame.
     */
    private static NativeImage grab(Minecraft mc, JsonObject a, int defaultWidth, int[] source) {
        try (NativeImage full = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            double scale = mc.getWindow().getGuiScale();
            int x = 0, y = 0, w = full.getWidth(), h = full.getHeight();
            if (a.has("crop")) {
                JsonArray c = a.getAsJsonArray("crop");
                x = Mth.clamp((int) Math.round(c.get(0).getAsDouble() * scale), 0, w - 1);
                y = Mth.clamp((int) Math.round(c.get(1).getAsDouble() * scale), 0, h - 1);
                w = Mth.clamp((int) Math.round(c.get(2).getAsDouble() * scale), 1, w - x);
                h = Mth.clamp((int) Math.round(c.get(3).getAsDouble() * scale), 1, h - y);
            }
            int want = a.has("width") ? a.get("width").getAsInt() : defaultWidth;
            int outW = want <= 0 ? w : Math.min(want, w), outH = Math.max(1, Math.round((float) h * outW / w));
            NativeImage out = new NativeImage(outW, outH, false);
            full.resizeSubRectTo(x, y, w, h, out);
            System.arraycopy(new int[] {x, y, w, h}, 0, source, 0, 4);
            return out;
        }
    }

    private static JsonObject capture(Minecraft mc, JsonObject a) {
        Path file = shotFile(a, "shot_");
        int[] source = new int[4];
        try (NativeImage out = grab(mc, a, 960, source)) {
            Files.createDirectories(file.getParent());
            out.writeToFile(file);
            JsonObject o = new JsonObject();
            o.addProperty("path", file.toAbsolutePath().toString());
            o.add("size", ints(out.getWidth(), out.getHeight()));
            o.add("source", ints(source));
            o.addProperty("guiScale", mc.getWindow().getGuiScale());
            o.addProperty("focused", focused(mc));
            o.add("screen", mc.screen == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(mc.screen.getClass().getSimpleName()));
            return o;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- frame sequences --------------------------------------------------------------------------------------------------

    /**
     * {@code frames} pictures (2 to 32, default 8) of the view as it is, one every {@code every_ticks} client ticks
     * (default 5) or every {@code every_ms} milliseconds, on ONE contact sheet with each frame's number and time, and
     * how much moved between them as numbers. {@code width} of one frame (default 240), {@code crop} [x, y, w, h] in GUI
     * pixels, {@code columns} (default 4), {@code heatmap} (a last cell: where it moved), {@code hide_hud}, {@code name}.
     * No camera arguments: the sequence is for motion in the view that is there (a seat's, a screen's).
     */
    private static JsonObject sequence(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        int n = a.has("frames") ? a.get("frames").getAsInt() : 8;
        boolean byMs = a.has("every_ms");
        int every = byMs ? a.get("every_ms").getAsInt() : a.has("every_ticks") ? a.get("every_ticks").getAsInt() : 5;
        if (n < 2 || n > 32) {
            throw new BridgeServer.Refused("frames: 2 to 32");
        }
        if (byMs && a.has("every_ticks")) {
            throw new BridgeServer.Refused("every_ticks or every_ms, not both");
        }
        if (every < 1 || (long) every * (n - 1) > (byMs ? 60_000 : 1200)) {
            throw new BridgeServer.Refused("the sequence may last a minute at most (frames - 1 times the interval: 1200 ticks, 60000 ms)");
        }
        int columns = Mth.clamp(a.has("columns") ? a.get("columns").getAsInt() : 4, 1, 8);
        boolean heat = a.has("heatmap") && a.get("heatmap").getAsBoolean();
        boolean hide = a.has("hide_hud") && a.get("hide_hud").getAsBoolean();
        Boolean was = hide ? GameThread.client(() -> {
            boolean before = mc.options.hideGui;
            mc.options.hideGui = true;
            return before;
        }) : null;
        List<int[]> frames = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        int[] source = new int[4], size = new int[2];
        long[] at = new long[n]; // when each frame was taken
        try {
            for (int i = 0; i < n; i++) {
                if (i > 0 && byMs) { // against the first frame, so a slow frame does not push the later ones
                    Thread.sleep(Math.max(0, i * (long) every - (System.nanoTime() - at[0]) / 1_000_000));
                } else if (i > 0) {
                    GameThread.ticks(every);
                }
                int index = i;
                frames.add(GameThread.frameEnd(i == 0 ? 2 : 1, () -> {
                    at[index] = System.nanoTime();
                    try (NativeImage shot = grab(mc, a, 240, source)) {
                        size[0] = shot.getWidth();
                        size[1] = shot.getHeight();
                        int[] rgb = new int[size[0] * size[1]];
                        for (int p = 0; p < rgb.length; p++) { // the image's pixels are ABGR
                            int c = shot.getPixelRGBA(p % size[0], p / size[0]);
                            rgb[p] = (c & 255) << 16 | (c & 0xFF00) | (c >> 16 & 255);
                        }
                        return rgb;
                    }
                }));
                labels.add((i + 1) + (byMs ? " +" + (at[i] - at[0]) / 1_000_000 + "ms" : " +" + i * every + "t"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        } finally {
            if (was != null) {
                GameThread.client(() -> mc.options.hideGui = was);
            }
        }
        int w = size[0], h = size[1];
        if (frames.stream().anyMatch(f -> f.length != w * h)) {
            throw new IllegalStateException("the window changed size during the sequence");
        }
        Sheet.Motion motion = Sheet.motion(frames, w, h);
        List<int[]> cells = new ArrayList<>(frames);
        if (heat) {
            cells.add(Sheet.heatmap(frames.get(0), motion));
            labels.add("motion");
        }
        Path file = shotFile(a, "seq_");
        java.awt.image.BufferedImage sheet = Sheet.sheet(cells, labels, w, h, Math.min(columns, cells.size()));
        try {
            Files.createDirectories(file.getParent());
            javax.imageio.ImageIO.write(sheet, "png", file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        double scale = mc.getWindow().getGuiScale(), perGui = (double) source[2] / w / scale; // GUI pixels per frame pixel
        JsonObject o = new JsonObject();
        o.addProperty("path", file.toAbsolutePath().toString());
        o.add("size", ints(sheet.getWidth(), sheet.getHeight()));
        o.addProperty("frames", n);
        o.addProperty(byMs ? "every_ms" : "every_ticks", every);
        o.add("frame_size", ints(w, h));
        JsonObject m = new JsonObject();
        JsonArray steps = new JsonArray();
        for (double d : motion.perStep()) {
            steps.add(round(d));
        }
        m.add("per_step", steps); // the mean change of a pixel from each frame to the next, 0-255
        m.addProperty("changed_pct", round(100 * motion.changedShare()));
        if (motion.box() != null) { // where it moved, in GUI pixels: fits `crop`
            int[] b = motion.box();
            JsonArray box = new JsonArray();
            box.add(round(source[0] / scale + b[0] * perGui));
            box.add(round(source[1] / scale + b[1] * perGui));
            box.add(round((b[2] - b[0]) * perGui));
            box.add(round((b[3] - b[1]) * perGui));
            m.add("box", box);
        }
        o.add("motion", m);
        o.addProperty("heatmap", heat);
        o.add("screen", GameThread.client(() -> mc.screen == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(mc.screen.getClass().getSimpleName())));
        return o;
    }

    // ---- commands ---------------------------------------------------------------------------------------------------------

    /** {@code cmd}: run on the integrated server as the player with permission 4; what it printed comes back. */
    private static JsonObject command(JsonObject a) {
        return run(a.get("cmd").getAsString());
    }

    /** {@code cmd} as the player at permission 4 (on the integrated server, or a multiplayer session's: {@link ServerSide}). */
    static JsonObject run(String cmd) {
        return ServerSide.command(cmd);
    }

    // ---- resources --------------------------------------------------------------------------------------------------------

    /** F3+T, and back only when the reload is done, its overlay has gone and whole frames have been drawn with the new packs. */
    private static JsonObject reload() {
        Minecraft mc = Minecraft.getInstance();
        long start = System.nanoTime();
        CompletableFuture<Void> done = GameThread.client(() -> mc.reloadResourcePacks());
        GameThread.await(done, 300);
        if (!GameThread.until(400, () -> mc.getOverlay() == null)) {
            throw new IllegalStateException("the reload finished but its overlay is still up");
        }
        GameThread.frames(3);
        JsonObject o = new JsonObject();
        o.addProperty("reloaded", true);
        o.addProperty("ms", (System.nanoTime() - start) / 1_000_000);
        return o;
    }

    /** Whether the window really has the keyboard focus (Minecraft.isWindowActive() starts true and only follows focus events). */
    private static boolean focused(Minecraft mc) {
        return org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(mc.getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_FOCUSED) == org.lwjgl.glfw.GLFW.GLFW_TRUE;
    }

    // ---- JSON helpers -----------------------------------------------------------------------------------------------------

    static Vec3 point(JsonElement e) {
        return ServerWork.point(e);
    }

    static JsonArray vec(Vec3 v) {
        JsonArray p = new JsonArray();
        p.add(round(v.x));
        p.add(round(v.y));
        p.add(round(v.z));
        return p;
    }

    static JsonArray ints(int... values) {
        JsonArray p = new JsonArray();
        for (int v : values) {
            p.add(v);
        }
        return p;
    }

    static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
