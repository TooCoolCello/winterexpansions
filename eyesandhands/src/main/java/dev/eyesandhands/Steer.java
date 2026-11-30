package dev.eyesandhands;

/**
 * The angles of {@link Walk}: plain maths, nothing of the game (SteerTest runs without it). Minecraft's angles: yaw 0
 * looks south (+z), 90 west, 180 north, -90 east; pitch 90 looks straight down.
 */
final class Steer {
    private Steer() {
    }

    /** The yaw that looks from x, z at tx, tz. */
    static double yawTo(double x, double z, double tx, double tz) {
        return Math.toDegrees(Math.atan2(-(tx - x), tz - z));
    }

    /** The pitch that looks at a point {@code up} higher and {@code flat} away on the ground. */
    static double pitchTo(double up, double flat) {
        return -Math.toDegrees(Math.atan2(up, flat));
    }

    /** An angle in -180 (included) to 180. */
    static double wrap(double degrees) {
        double d = degrees % 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** {@code yaw} turned towards {@code target} the short way, by {@code maxStep} degrees at most (a tick's turn). */
    static double turn(double yaw, double target, double maxStep) {
        double d = wrap(target - yaw);
        return yaw + Math.max(-maxStep, Math.min(maxStep, d));
    }

    /**
     * The yaw a share {@code f} (0 to 1, smoothstep: it starts and stops gently) of the way from {@code from} to
     * {@code to}, never passing the direction opposite {@code base}. A standing player: base = from, which is the short
     * way round. A seated one: base = the seat's yaw, so the head turns across the front and never through its back,
     * where a seat clamps it.
     */
    static double easeYaw(double from, double to, double f, double base) {
        double a = wrap(from - base), b = wrap(to - base);
        return base + a + (b - a) * smooth(f);
    }

    static double smooth(double f) {
        double x = Math.max(0, Math.min(1, f));
        return x * x * (3 - 2 * x);
    }
}
