package dev.eyesandhands;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The actor's angles (D384): the yaw to a point, a tick's turn the short way and no faster, a head turn that never passes a seat's back. */
class SteerTest {
    @Test
    void yawToAPointIsMinecrafts() {
        assertEquals(0, Steer.yawTo(5, 5, 5, 9), 1e-9);       // south (+z)
        assertEquals(90, Steer.yawTo(5, 5, 1, 5), 1e-9);      // west (-x)
        assertEquals(180, Math.abs(Steer.yawTo(5, 5, 5, 1)), 1e-9); // north
        assertEquals(-90, Steer.yawTo(5, 5, 9, 5), 1e-9);     // east
        assertEquals(-45, Steer.yawTo(0, 0, 3, 3), 1e-9);
        assertEquals(-45, Steer.pitchTo(2, 2), 1e-9);         // up is negative
        assertEquals(90, Steer.pitchTo(-1, 0), 1e-9);
    }

    @Test
    void aTickTurnsTheShortWayAndNoFasterThanItsLimit() {
        assertEquals(18, Steer.turn(0, 90, 18), 1e-9);
        assertEquals(-18, Steer.turn(0, -90, 18), 1e-9);
        assertEquals(188, Steer.turn(170, -170, 18), 1e-9);   // over the 180 seam: 20 degrees away, not 340
        assertEquals(-175, Steer.wrap(Steer.turn(170, -175, 18)), 1e-9); // nearer than the limit: there
        assertEquals(42, Steer.turn(42, 42 + 720, 18), 1e-9);
        assertEquals(-180, Steer.wrap(180), 0);
        assertEquals(179, Steer.wrap(-181), 1e-9);
        double yaw = 100; // a walk's turn ends on its target
        for (int i = 0; i < 20; i++) {
            yaw = Steer.turn(yaw, -120, 18);
        }
        assertEquals(-120, Steer.wrap(yaw), 1e-9);
    }

    @Test
    void aHeadTurnEasesAndASeatedOneCrossesTheFront() {
        // standing (base = from): the short way, over the seam
        assertEquals(170, Steer.easeYaw(170, -170, 0, 170), 1e-9);
        assertEquals(180, Steer.easeYaw(170, -170, 0.5, 170), 1e-9);
        assertEquals(190, Steer.easeYaw(170, -170, 1, 170), 1e-9);
        assertEquals(170 + 20 * 0.15625, Steer.easeYaw(170, -170, 0.25, 170), 1e-9); // smoothstep
        // seated, the seat facing north (180): from 100 right of the front to 100 left goes through the front, not the back
        double mid = Steer.easeYaw(180 + 100, 180 - 100, 0.5, 180);
        assertEquals(180, mid, 1e-9);
        assertEquals(80, Steer.wrap(Steer.easeYaw(280, 80, 1, 180)), 1e-9);
        for (double f = 0; f <= 1; f += 0.05) {
            assertEquals(true, Math.abs(Steer.wrap(Steer.easeYaw(280, 80, f, 180) - 180)) <= 100 + 1e-9);
        }
    }
}
