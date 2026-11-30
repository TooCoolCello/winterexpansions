package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * An actor that moves like a person (D384, the trailer's): {@code walk_to} turns the client's own player towards each
 * waypoint, a few degrees a tick, and walks there by holding its forward key mapping down in-process (no OS input);
 * {@code look_at} eases the head to a point or to angles, also in a seat (the seat's own clamp stays). Both answer at
 * once; {@code walk_status} says how far it is. Everything runs on the client thread, a tick at a time, before the
 * player's own tick reads the keys and the angles.
 *
 * <p>In a seat the turn reaches the server and every client (the player's yaw and pitch change), but the casino mod
 * draws a player on a table's stool with the head straight ahead whatever they look at (its HumanoidModelMixin, D87):
 * there the turn does not show. It shows standing, and in a lounge chair.
 */
final class Walk {
    private static final double ARRIVE = 0.4, PASS = 0.6; // blocks from the last waypoint / from one on the way
    private static final double TURN = 18, FACING = 50;  // degrees a tick; walks only when the waypoint is this near ahead

    private static double[][] path;
    private static int index, ticks, timeout;
    private static boolean sprint;
    private static String state = "idle"; // idle, walking, arrived, timeout, stopped

    private static int lookTicks, lookOf;
    private static double lookFromYaw, lookToYaw, lookFromPitch, lookToPitch, lookBase;

    private Walk() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Pre e) -> tick());
    }

    static void routes(BridgeServer s) {
        s.route("walk_to", a -> GameThread.client(() -> walkTo(a)));
        s.route("walk_status", a -> GameThread.client(() -> {
            if (a.has("stop") && a.get("stop").getAsBoolean() && state.equals("walking")) {
                end("stopped");
            }
            return status();
        }));
        s.route("look_at", a -> GameThread.client(() -> lookAt(a)));
    }

    private static LocalPlayer player() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            throw new BridgeServer.Refused("no world is loaded");
        }
        return p;
    }

    /** {@code pos} [x, y, z] or {@code path} [[x, y, z], ...] (feet; y is not used), {@code sprint}, {@code timeout_ticks} (200). */
    private static JsonObject walkTo(JsonObject a) {
        LocalPlayer p = player();
        if (a.has("pos") == a.has("path")) {
            throw new BridgeServer.Refused("give pos [x, y, z] or path [[x, y, z], ...]");
        }
        if (p.isPassenger()) {
            throw new BridgeServer.Refused("the player sits: stand up first");
        }
        JsonArray points = a.has("path") ? a.getAsJsonArray("path") : new JsonArray();
        if (a.has("pos")) {
            points.add(a.get("pos"));
        }
        if (points.isEmpty()) {
            throw new BridgeServer.Refused("path: one waypoint at least");
        }
        double[][] to = new double[points.size()][];
        for (int i = 0; i < to.length; i++) {
            Vec3 v = Eyes.point(points.get(i));
            to[i] = new double[] {v.x, v.y, v.z};
        }
        int max = a.has("timeout_ticks") ? a.get("timeout_ticks").getAsInt() : 200;
        if (max < 1 || max > 6000) {
            throw new BridgeServer.Refused("timeout_ticks: 1 to 6000 (five minutes)");
        }
        if (p.getAbilities().flying) { // camera_set leaves a creative player flying: down on its feet
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
        path = to;
        index = 0;
        ticks = 0;
        timeout = max;
        sprint = a.has("sprint") && a.get("sprint").getAsBoolean();
        lookTicks = 0;
        state = "walking";
        return status();
    }

    /** {@code pos} [x, y, z] to face, or {@code yaw} and/or {@code pitch}; {@code ticks} the turn takes (10). */
    private static JsonObject lookAt(JsonObject a) {
        LocalPlayer p = player();
        if (state.equals("walking")) {
            throw new BridgeServer.Refused("the player is walking (its yaw is the way it goes): wait for walk_status, or stop it");
        }
        if (!a.has("pos") && !a.has("yaw") && !a.has("pitch")) {
            throw new BridgeServer.Refused("give pos [x, y, z], or yaw and/or pitch");
        }
        int n = a.has("ticks") ? a.get("ticks").getAsInt() : 10;
        if (n < 1 || n > 1200) {
            throw new BridgeServer.Refused("ticks: 1 to 1200");
        }
        lookFromYaw = p.getYRot();
        lookFromPitch = p.getXRot();
        if (a.has("pos")) {
            Vec3 to = Eyes.point(a.get("pos")).subtract(p.getEyePosition());
            double flat = Math.hypot(to.x, to.z);
            lookToYaw = flat < 1e-4 ? lookFromYaw : Steer.yawTo(0, 0, to.x, to.z);
            lookToPitch = Steer.pitchTo(to.y, flat);
        } else {
            lookToYaw = a.has("yaw") ? a.get("yaw").getAsDouble() : lookFromYaw;
            lookToPitch = a.has("pitch") ? a.get("pitch").getAsDouble() : lookFromPitch;
        }
        lookToPitch = Math.max(-90, Math.min(90, lookToPitch));
        // in a seat the head turns across the seat's front, never through its back (where the seat clamps it)
        lookBase = p.getVehicle() != null ? p.getVehicle().getYRot() : lookFromYaw;
        lookOf = n;
        lookTicks = n;
        JsonObject o = status();
        o.addProperty("to_yaw", Eyes.round(Steer.wrap(lookToYaw)));
        o.addProperty("to_pitch", Eyes.round(lookToPitch));
        o.addProperty("seated", p.isPassenger()); // a seat may clamp the yaw (the casino's: 105 degrees each side)
        return o;
    }

    private static void end(String how) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.keyUp.setDown(false);
        mc.options.keySprint.setDown(false);
        state = how;
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            if (state.equals("walking")) {
                end("stopped");
            }
            lookTicks = 0;
            return;
        }
        if (lookTicks > 0) {
            lookTicks--;
            double f = 1 - (double) lookTicks / lookOf;
            p.setYRot((float) Steer.easeYaw(lookFromYaw, lookToYaw, f, lookBase));
            p.setXRot((float) (lookFromPitch + (lookToPitch - lookFromPitch) * Steer.smooth(f)));
        }
        if (!state.equals("walking")) {
            return;
        }
        if (p.isPassenger() || ++ticks > timeout) {
            end(p.isPassenger() ? "stopped" : "timeout");
            return;
        }
        while (distance(p) <= (index == path.length - 1 ? ARRIVE : PASS)) {
            if (++index == path.length) {
                index--;
                end("arrived");
                return;
            }
        }
        double want = Steer.yawTo(p.getX(), p.getZ(), path[index][0], path[index][2]);
        double yaw = Steer.turn(p.getYRot(), want, TURN);
        p.setYRot((float) yaw);
        p.setXRot(p.getXRot() * 0.8f); // eyes ahead
        // the keys are set again every tick: a screen that opens or closes releases every key mapping
        boolean facing = Math.abs(Steer.wrap(want - yaw)) < FACING;
        mc.options.keyUp.setDown(facing);
        mc.options.keySprint.setDown(facing && sprint);
    }

    private static double distance(LocalPlayer p) {
        return Math.hypot(path[index][0] - p.getX(), path[index][2] - p.getZ());
    }

    private static JsonObject status() {
        LocalPlayer p = player();
        JsonObject o = new JsonObject();
        o.addProperty("state", state);
        if (path != null) {
            o.addProperty("waypoint", index + 1);
            o.addProperty("waypoints", path.length);
            o.addProperty("distance", Eyes.round(distance(p)));
            o.addProperty("ticks", ticks);
        }
        o.addProperty("look_ticks_left", lookTicks);
        o.add("pos", Eyes.vec(p.position()));
        o.addProperty("yaw", Eyes.round(Steer.wrap(p.getYRot())));
        o.addProperty("pitch", Eyes.round(p.getXRot()));
        return o;
    }
}
