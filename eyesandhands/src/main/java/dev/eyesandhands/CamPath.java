package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A camera path for the cinematic rig ({@link Cam}): keyframes in, a pose for any time out. Plain maths, nothing of the
 * game (CamPathTest runs without it). Angles are Minecraft's: yaw 0 looks south (+z), 90 west, 180 north; pitch 90 down.
 *
 * <pre>
 * {"keyframes": [
 *   {"t": 0, "pos": [x, y, z], "yaw": 180, "pitch": 0, "roll": 0, "fov": 70, "ease": "linear"},
 *   {"t": 2, "pos": [x, y, z], "look_at": [x, y, z]},
 *   {"t": 4, "orbit": {"centre": [x, y, z], "radius": [5, 2.5], "height": [2, 1], "angle": [0, 400],
 *                      "look_offset": [0, 0.2, 0], "track": {"wheel": [x, y, z], "offset": 20, "blend": 0.5}}},
 *   {"t": 10}]}
 * </pre>
 *
 * <ul>
 * <li>{@code t} seconds, rising. {@code ease} shapes the segment that starts at its keyframe: {@code smooth} (the
 * default, smoothstep: it starts and stops at the keyframes), {@code linear} (passes a keyframe at speed), {@code in},
 * {@code out}, {@code inout} (cubic).</li>
 * <li>{@code pos} goes through a centripetal Catmull-Rom spline. {@code yaw} (unwrapped the shortest way), {@code pitch},
 * {@code roll} and {@code fov} go through a Catmull-Rom spline over time; one left out keeps the keyframe before's.</li>
 * <li>{@code look_at}: the keyframe looks at this point. Between two such keyframes the camera tracks the point (it moves
 * from one to the other); between one and a free keyframe the look blends in or out.</li>
 * <li>{@code orbit}: the segment from this keyframe to the next circles {@code centre}: {@code angle} [start, end] in
 * degrees is where the camera stands as seen from the centre (0 south of it, 90 west, 180 north; the end may be more
 * than 360 away), {@code radius} and {@code height} (above the centre) a number or [start, end], so a spiral pushes in.
 * It looks at the centre plus {@code look_offset}. Both keyframes take their {@code pos} from the orbit.</li>
 * <li>{@code track} (in an orbit): the angle follows the roulette ball of the wheel at this block ({@link Tracker})
 * plus {@code offset}, blended in from the keyframed angle over the first {@code blend} seconds the ball is there;
 * radius and height stay keyframed. Without a ball the keyframed angle plays. Where it ends depends on the spin: make
 * it the last segment.</li>
 * </ul>
 */
final class CamPath {
    /**
     * Where a tracked orbit stands this frame: the ball's angle round its wheel in an orbit's terms (degrees), blended in
     * from {@code key} (the keyframed angle, less the offset) over {@code blend} seconds ({@link #blendIn}); NaN: no ball.
     */
    interface Tracker {
        double angle(double[] wheel, double key, double blend);
    }

    /** From {@code key} to {@code ball} over the first {@code blend} seconds the ball is followed. */
    static double blendIn(double key, double ball, double since, double blend) {
        return key + (blend <= 0 ? 1 : ease(0, since / blend)) * (ball - key);
    }

    private static final class Key {
        double t, yaw, pitch, roll, fov;
        double[] pos, look; // look: what this keyframe looks at, or null (free)
        int ease;
        // an orbit from this keyframe to the next, or centre == null
        double[] centre, offset, wheel;
        double r0, r1, h0, h1, a0, a1, trackOffset, blend;
    }

    private static final String[] EASES = {"smooth", "linear", "in", "out", "inout"};
    private final Key[] keys;

    private CamPath(Key[] keys) {
        this.keys = keys;
    }

    double start() {
        return keys[0].t;
    }

    double end() {
        return keys[keys.length - 1].t;
    }

    int keyframes() {
        return keys.length;
    }

    /** {minX, minY, minZ, maxX, maxY, maxZ} of the camera over the path (a tracked orbit: its keyframed angles). */
    double[] bounds() {
        double[] b = {1e30, 1e30, 1e30, -1e30, -1e30, -1e30};
        int n = (int) Math.min(20_000, Math.ceil((end() - start()) / 0.05));
        for (int i = 0; i <= n; i++) {
            double[] p = at(start() + (end() - start()) * i / Math.max(1, n), null);
            for (int k = 0; k < 3; k++) {
                b[k] = Math.min(b[k], p[k]);
                b[3 + k] = Math.max(b[3 + k], p[k]);
            }
        }
        return b;
    }

    // ---- reading ----------------------------------------------------------------------------------------------------------

    static CamPath parse(JsonObject o) {
        JsonElement list = o.get("keyframes");
        if (list == null || !list.isJsonArray() || list.getAsJsonArray().size() < 2) {
            throw new IllegalArgumentException("a path is {\"keyframes\": [...]} with two keyframes or more");
        }
        JsonArray a = list.getAsJsonArray();
        Key[] keys = new Key[a.size()];
        for (int i = 0; i < keys.length; i++) {
            String at = "keyframe " + i + ": ";
            JsonObject j = a.get(i).getAsJsonObject();
            Key k = keys[i] = new Key(), prev = i == 0 ? null : keys[i - 1];
            k.t = num(j, "t", Double.NaN, at);
            if (Double.isNaN(k.t) || prev != null && k.t <= prev.t) {
                throw new IllegalArgumentException(at + "t (seconds) must be given and rise");
            }
            String ease = j.has("ease") ? j.get("ease").getAsString() : EASES[0];
            k.ease = java.util.Arrays.asList(EASES).indexOf(ease);
            if (k.ease < 0) {
                throw new IllegalArgumentException(at + "ease is one of " + String.join(", ", EASES));
            }
            k.pos = j.has("pos") ? vec(j.get("pos"), at + "pos") : null;
            k.look = j.has("look_at") ? vec(j.get("look_at"), at + "look_at") : null;
            if (j.has("orbit")) {
                if (i == keys.length - 1) {
                    throw new IllegalArgumentException(at + "an orbit runs to the next keyframe: the last one cannot start one");
                }
                orbit(k, j.getAsJsonObject("orbit"), at + "orbit: ");
            }
            // where the camera stands: its own pos, its orbit's start, the end of the orbit before; they must agree
            double[] ends = prev != null && prev.centre != null ? onOrbit(prev, 1, prev.a1) : null, starts = k.centre != null ? onOrbit(k, 0, k.a0) : null;
            for (double[] p : new double[][] {starts, ends}) {
                if (p != null && k.pos != null && dist(p, k.pos) > 0.05) {
                    throw new IllegalArgumentException(at + "pos " + java.util.Arrays.toString(k.pos) + " is not where its orbit puts it "
                            + java.util.Arrays.toString(p) + ": leave pos out, or make the orbits meet");
                }
                k.pos = k.pos == null ? p : k.pos;
            }
            if (k.pos == null) {
                throw new IllegalArgumentException(at + "needs pos [x, y, z] (or an orbit)");
            }
            double[] target = k.look != null ? k.look : k.centre != null ? add(k.centre, k.offset) : prev != null && prev.centre != null ? add(prev.centre, prev.offset) : null;
            if (target != null && !j.has("yaw")) {
                double[] look = angles(k.pos, target, prev == null ? 0 : prev.yaw);
                k.yaw = look[0];
                k.pitch = look[1];
            } else {
                k.yaw = num(j, "yaw", prev == null ? 0 : prev.yaw, at);
                k.pitch = num(j, "pitch", prev == null ? 0 : prev.pitch, at);
            }
            if (prev != null) {
                k.yaw = prev.yaw + wrap(k.yaw - prev.yaw); // the shortest way round from the keyframe before
            }
            k.roll = num(j, "roll", prev == null ? 0 : prev.roll, at);
            k.fov = num(j, "fov", prev == null ? 70 : prev.fov, at);
            if (k.fov < 1 || k.fov > 170 || Math.abs(k.pitch) > 90) {
                throw new IllegalArgumentException(at + "fov is 1 to 170 degrees, pitch -90 to 90");
            }
        }
        return new CamPath(keys);
    }

    private static void orbit(Key k, JsonObject j, String at) {
        k.centre = vec(j.get("centre"), at + "centre");
        k.offset = j.has("look_offset") ? vec(j.get("look_offset"), at + "look_offset") : new double[3];
        double[] r = pair(j.get("radius"), at + "radius"), h = j.has("height") ? pair(j.get("height"), at + "height") : new double[2];
        double[] a = pair(j.get("angle"), at + "angle");
        k.r0 = r[0];
        k.r1 = r[1];
        k.h0 = h[0];
        k.h1 = h[1];
        k.a0 = a[0];
        k.a1 = a[1];
        if (k.r0 <= 0 || k.r1 <= 0) {
            throw new IllegalArgumentException(at + "radius must be more than 0");
        }
        if (j.has("track")) {
            JsonObject tr = j.getAsJsonObject("track");
            k.wheel = vec(tr.get("wheel"), at + "track.wheel");
            k.trackOffset = num(tr, "offset", 0, at);
            k.blend = num(tr, "blend", 0.5, at);
        }
    }

    private static double num(JsonObject j, String name, double otherwise, String at) {
        if (!j.has(name)) {
            return otherwise;
        }
        double v = j.get(name).getAsDouble();
        if (!Double.isFinite(v)) {
            throw new IllegalArgumentException(at + name + " is not a number");
        }
        return v;
    }

    private static double[] vec(JsonElement e, String what) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException(what + " is [x, y, z]");
        }
        JsonArray a = e.getAsJsonArray();
        return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    /** A number (the same at both ends) or [start, end]. */
    private static double[] pair(JsonElement e, String what) {
        if (e != null && e.isJsonPrimitive()) {
            return new double[] {e.getAsDouble(), e.getAsDouble()};
        }
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 2) {
            throw new IllegalArgumentException(what + " is a number or [start, end]");
        }
        return new double[] {e.getAsJsonArray().get(0).getAsDouble(), e.getAsJsonArray().get(1).getAsDouble()};
    }

    // ---- a pose -----------------------------------------------------------------------------------------------------------

    /** {x, y, z, yaw, pitch, roll, fov} at {@code t} seconds (held at the path's ends). {@code tracker} may be null. */
    double[] at(double t, Tracker tracker) {
        t = Math.max(start(), Math.min(end(), t));
        int i = 0;
        while (i < keys.length - 2 && t >= keys[i + 1].t) {
            i++;
        }
        Key a = keys[i], b = keys[i + 1];
        double s = ease(a.ease, (t - a.t) / (b.t - a.t)), eased = a.t + s * (b.t - a.t);
        double[] out = new double[7];
        out[5] = scalar(i, eased, 2);
        out[6] = Math.max(1, Math.min(170, scalar(i, eased, 3)));
        double[] pos, look;
        if (a.centre != null) {
            double angle = a.a0 + (a.a1 - a.a0) * s;
            if (a.wheel != null && tracker != null) {
                double ball = tracker.angle(a.wheel, angle - a.trackOffset, a.blend);
                if (!Double.isNaN(ball)) {
                    angle = ball + a.trackOffset;
                }
            }
            pos = onOrbit(a, s, angle);
            look = angles(pos, add(a.centre, a.offset), a.yaw);
        } else {
            pos = position(i, s);
            look = new double[] {scalar(i, eased, 0), scalar(i, eased, 1)};
            double[] to = b.look != null ? b.look : b.centre != null ? add(b.centre, b.offset) : null;
            if (a.look != null || to != null) {
                double[] target = a.look == null ? to : to == null ? a.look : lerp(a.look, to, s);
                double[] aimed = angles(pos, target, look[0]);
                double w = a.look != null && to != null ? 1 : to != null ? ease(0, s) : 1 - ease(0, s);
                look[0] += w * wrap(aimed[0] - look[0]);
                look[1] += w * (aimed[1] - look[1]);
            }
        }
        System.arraycopy(pos, 0, out, 0, 3);
        out[3] = look[0];
        out[4] = Math.max(-90, Math.min(90, look[1]));
        return out;
    }

    private static double[] onOrbit(Key k, double s, double angle) {
        double r = k.r0 + (k.r1 - k.r0) * s, rad = Math.toRadians(angle);
        return new double[] {k.centre[0] - Math.sin(rad) * r, k.centre[1] + k.h0 + (k.h1 - k.h0) * s, k.centre[2] + Math.cos(rad) * r};
    }

    /** Centripetal Catmull-Rom through the keyframes' positions, {@code s} of the way from i to i + 1. */
    private double[] position(int i, double s) {
        double[] p1 = keys[i].pos, p2 = keys[i + 1].pos;
        double[] p0 = i > 0 ? keys[i - 1].pos : lerp(p2, p1, 2), p3 = i + 2 < keys.length ? keys[i + 2].pos : lerp(p1, p2, 2); // mirrored past the ends
        double k1 = knot(p0, p1), k2 = k1 + knot(p1, p2), k3 = k2 + knot(p2, p3), k = k1 + s * (k2 - k1);
        double[] out = new double[3];
        for (int c = 0; c < 3; c++) {
            out[c] = spline(p0[c], p1[c], p2[c], p3[c], 0, k1, k2, k3, k);
        }
        return out;
    }

    private static double knot(double[] a, double[] b) {
        return Math.max(1e-4, Math.sqrt(dist(a, b)));
    }

    /** Catmull-Rom through one value of the keyframes (0 yaw, 1 pitch, 2 roll, 3 fov) with their times as knots. */
    private double scalar(int i, double t, int which) {
        Key k1 = keys[i], k2 = keys[i + 1];
        double v1 = value(k1, which), v2 = value(k2, which), t1 = k1.t, t2 = k2.t;
        boolean first = i == 0, last = i + 2 >= keys.length; // mirrored past the ends, as the positions are
        return spline(first ? 2 * v1 - v2 : value(keys[i - 1], which), v1, v2, last ? 2 * v2 - v1 : value(keys[i + 2], which),
                first ? 2 * t1 - t2 : keys[i - 1].t, t1, t2, last ? 2 * t2 - t1 : keys[i + 2].t, t);
    }

    private static double value(Key k, int which) {
        return which == 0 ? k.yaw : which == 1 ? k.pitch : which == 2 ? k.roll : k.fov;
    }

    /** Barry and Goldman's form of a Catmull-Rom segment between p1 (knot k1) and p2 (knot k2), at knot k. */
    static double spline(double p0, double p1, double p2, double p3, double k0, double k1, double k2, double k3, double k) {
        double a1 = (k1 - k) / (k1 - k0) * p0 + (k - k0) / (k1 - k0) * p1;
        double a2 = (k2 - k) / (k2 - k1) * p1 + (k - k1) / (k2 - k1) * p2;
        double a3 = (k3 - k) / (k3 - k2) * p2 + (k - k2) / (k3 - k2) * p3;
        double b1 = (k2 - k) / (k2 - k0) * a1 + (k - k0) / (k2 - k0) * a2;
        double b2 = (k3 - k) / (k3 - k1) * a2 + (k - k1) / (k3 - k1) * a3;
        return (k2 - k) / (k2 - k1) * b1 + (k - k1) / (k2 - k1) * b2;
    }

    /** 0 smooth (smoothstep), 1 linear, 2 in, 3 out, 4 inout (cubic), of u in 0..1. */
    static double ease(int kind, double u) {
        u = Math.max(0, Math.min(1, u));
        return switch (kind) {
            case 1 -> u;
            case 2 -> u * u * u;
            case 3 -> 1 - Math.pow(1 - u, 3);
            case 4 -> u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2;
            default -> u * u * (3 - 2 * u);
        };
    }

    /** An angle difference brought into -180..180. */
    static double wrap(double degrees) {
        double d = degrees % 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** {yaw, pitch} that look from {@code eye} at {@code target}; the yaw is the turn nearest {@code near} (kept when looking straight up or down). */
    static double[] angles(double[] eye, double[] target, double near) {
        double x = target[0] - eye[0], y = target[1] - eye[1], z = target[2] - eye[2], flat = Math.hypot(x, z);
        double yaw = flat < 1e-6 ? near : near + wrap(Math.toDegrees(Math.atan2(-x, z)) - near);
        return new double[] {yaw, -Math.toDegrees(Math.atan2(y, flat))};
    }

    private static double[] lerp(double[] a, double[] b, double s) {
        return new double[] {a[0] + (b[0] - a[0]) * s, a[1] + (b[1] - a[1]) * s, a[2] + (b[2] - a[2]) * s};
    }

    private static double[] add(double[] a, double[] b) {
        return new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double dist(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }
}
