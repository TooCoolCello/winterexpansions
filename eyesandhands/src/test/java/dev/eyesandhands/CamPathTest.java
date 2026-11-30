package dev.eyesandhands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** The rig's path maths: the spline meets its keyframes and never jumps, angles take the short way, orbits, look_at, tracking. */
class CamPathTest {
    private static CamPath path(String keyframes) {
        return CamPath.parse(JsonParser.parseString("{\"keyframes\":[" + keyframes + "]}").getAsJsonObject());
    }

    /** The point one block along the pose's view direction. */
    private static double[] ahead(double[] p, double d) {
        double yaw = Math.toRadians(p[3]), pitch = Math.toRadians(p[4]);
        return new double[] {p[0] - Math.sin(yaw) * Math.cos(pitch) * d, p[1] - Math.sin(pitch) * d, p[2] + Math.cos(yaw) * Math.cos(pitch) * d};
    }

    @Test
    void aDollyIsStraightAndEased() {
        CamPath linear = path("{t:0,pos:[7.5,-58.4,32.5],yaw:180,pitch:0,fov:70,ease:'linear'},{t:6,pos:[7.5,-58.4,10.5],fov:50}");
        assertEquals(6, linear.end(), 0);
        double[] mid = linear.at(3, null);
        assertEquals(7.5, mid[0], 1e-9);
        assertEquals(21.5, mid[2], 1e-9);
        assertEquals(180, mid[3], 1e-9);
        assertEquals(60, mid[6], 1e-9);
        assertEquals(27, linear.at(1.5, null)[2], 1e-9);
        // the default starts and stops: smoothstep(0.25) = 0.15625
        CamPath smooth = path("{t:0,pos:[0,0,0],yaw:0,pitch:0},{t:4,pos:[0,0,16]}");
        assertEquals(16 * 0.15625, smooth.at(1, null)[2], 1e-9);
        assertEquals(0, smooth.at(-5, null)[2], 0); // held at the ends
        assertEquals(16, smooth.at(99, null)[2], 0);
        assertEquals(1, CamPath.ease(4, 1), 0);
        assertEquals(0.125, CamPath.ease(2, 0.5), 1e-12);
        assertEquals(0.875, CamPath.ease(3, 0.5), 1e-12);
        double[] box = linear.bounds();
        assertEquals(10.5, box[2], 1e-9);
        assertEquals(32.5, box[5], 1e-9);
    }

    @Test
    void theSplineMeetsEveryKeyframeAndNeverJumps() {
        CamPath p = path("{t:0,pos:[0,0,0],yaw:170,pitch:0,ease:'linear'},{t:1,pos:[4,1,0],yaw:-170,pitch:10,roll:5,fov:60,ease:'linear'},"
                + "{t:2,pos:[4,2,5],yaw:-100,pitch:-20,ease:'linear'},{t:4,pos:[0,0,5],yaw:90,pitch:0,fov:30}");
        assertEquals(4, p.at(1, null)[0], 1e-9);
        assertEquals(1, p.at(1, null)[1], 1e-9);
        assertEquals(5, p.at(2, null)[2], 1e-9);
        assertEquals(10, p.at(1, null)[4], 1e-9);
        assertEquals(5, p.at(1, null)[5], 1e-9);
        assertEquals(60, p.at(1, null)[6], 1e-9);
        // 170 to -170 is 20 degrees through 180, not 340 through 0
        assertEquals(180, Math.abs(CamPath.wrap(p.at(0.5, null)[3])), 5);
        double[] last = p.at(0, null);
        for (int i = 1; i <= 4000; i++) {
            double[] now = p.at(i / 1000.0, null);
            assertTrue(CamPath.dist(now, last) < 0.02, "a jump at " + i / 1000.0 + " s");
            assertTrue(Math.abs(now[3] - last[3]) < 0.5 && Math.abs(now[4] - last[4]) < 0.5 && Math.abs(now[6] - last[6]) < 0.2, "the lens jumps at " + i / 1000.0 + " s");
            last = now;
        }
        assertEquals(-20, CamPath.wrap(340), 0);
        assertEquals(-180, CamPath.wrap(180), 0);
        assertEquals(170, CamPath.wrap(-190), 0);
    }

    @Test
    void lookAtAimsAtItsPointAndBlendsWithAFreeKeyframe() {
        CamPath p = path("{t:0,pos:[0,0,0],yaw:0,pitch:0,ease:'linear'},{t:2,pos:[10,0,0],look_at:[5,-3,8],ease:'linear'},{t:4,pos:[10,4,10],look_at:[5,-3,8]}");
        for (double t : new double[] {2, 2.7, 3.3, 4}) { // between two look_at keyframes: on the point all the way
            double[] pose = p.at(t, null), target = {5, -3, 8};
            assertEquals(0, CamPath.dist(ahead(pose, CamPath.dist(pose, target)), target), 1e-6, "not on the point at " + t);
        }
        assertEquals(0, p.at(0, null)[3], 1e-9);
        double[] last = p.at(0, null);
        for (int i = 1; i <= 4000; i++) { // free into look_at: no step
            double[] now = p.at(i / 1000.0, null);
            assertTrue(Math.abs(now[3] - last[3]) < 0.5 && Math.abs(now[4] - last[4]) < 0.5, "the look jumps at " + i / 1000.0 + " s");
            last = now;
        }
    }

    @Test
    void anOrbitSpiralsInLookingAtItsCentre() {
        CamPath p = path("{t:0,orbit:{centre:[15,-59,-9],radius:[6,2],height:[3,1],angle:[0,720],look_offset:[0,0.5,0]},fov:60,ease:'linear'},{t:8,fov:40}");
        double[] start = p.at(0, null), mid = p.at(4, null), end = p.at(8, null);
        assertEquals(15, start[0], 1e-9); // angle 0: south of the centre
        assertEquals(-3, start[2], 1e-9);
        assertEquals(-56, start[1], 1e-9);
        assertEquals(180, Math.abs(CamPath.wrap(start[3])), 1e-6); // looking north, at the centre
        assertEquals(15, mid[0], 1e-6); // a whole turn later: south again, half way in
        assertEquals(-5, mid[2], 1e-6);
        assertEquals(-57, mid[1], 1e-9);
        assertEquals(-7, end[2], 1e-6);
        double[] quarter = p.at(1, null); // 90 degrees: west of the centre
        assertEquals(15 - 5.5, quarter[0], 1e-6);
        assertEquals(-9, quarter[2], 1e-6);
        double[] target = {15, -58.5, -9};
        assertEquals(0, CamPath.dist(ahead(quarter, CamPath.dist(quarter, target)), target), 1e-6);
        double[] box = p.bounds();
        assertEquals(9.5, box[0], 0.05);
        assertEquals(-3, box[5], 1e-9);
    }

    @Test
    void aTrackedOrbitTurnsWithTheBall() {
        CamPath p = path("{t:0,orbit:{centre:[0,0,0],radius:[4,2],angle:[0,90],track:{wheel:[0,0,0],offset:20,blend:1}},ease:'linear'},{t:4}");
        double[] pose = p.at(2, (wheel, key, blend) -> 200); // the tracker says 200 degrees: the camera stands there plus the offset
        assertEquals(-Math.sin(Math.toRadians(220)) * 3, pose[0], 1e-9);
        assertEquals(Math.cos(Math.toRadians(220)) * 3, pose[2], 1e-9);
        double[] noBall = p.at(2, (wheel, key, blend) -> Double.NaN); // no ball: the keyframes
        assertEquals(-Math.sin(Math.toRadians(45)) * 3, noBall[0], 1e-9);
        double[] asked = new double[2];
        p.at(2, (wheel, key, blend) -> {
            asked[0] = key;
            asked[1] = blend;
            return key;
        });
        assertEquals(45 - 20, asked[0], 1e-9); // the keyframed angle, less the offset
        assertEquals(1, asked[1], 0);
        // the blend from the keyframed angle to the ball, from the moment the ball is followed
        assertEquals(45, CamPath.blendIn(45, 200, 0, 1), 1e-9);
        assertEquals(122.5, CamPath.blendIn(45, 200, 0.5, 1), 1e-9);
        assertEquals(200, CamPath.blendIn(45, 200, 3, 1), 1e-9);
        assertEquals(200, CamPath.blendIn(45, 200, 0, 0), 1e-9);
    }

    @Test
    void aBadPathIsRefusedWithItsReason() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> path("{t:0,pos:[0,0,0]},{t:0,pos:[1,0,0]}")).getMessage().contains("rise"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> path("{t:0,pos:[0,0,0]},{t:1}")).getMessage().contains("pos"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> path("{t:0,pos:[0,0,0],ease:'bouncy'},{t:1,pos:[1,0,0]}")).getMessage().contains("ease"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> path("{t:0,pos:[0,0,0]}")).getMessage().contains("two keyframes"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> path("{t:0,orbit:{centre:[0,0,0],radius:3,angle:[0,90]}},{t:1,pos:[9,9,9]}")).getMessage().contains("orbit puts it"));
    }
}
