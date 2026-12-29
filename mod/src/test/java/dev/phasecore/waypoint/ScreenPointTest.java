package dev.phasecore.waypoint;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A camera at the origin that looks along -Z, on a screen of 400 by 200. */
class ScreenPointTest {
    private static final Matrix4f VIEW = new Matrix4f().perspective((float) Math.toRadians(90), 2f, 0.05f, 1000f);

    private static ScreenPoint at(float x, float y, float z) {
        ScreenPoint p = new ScreenPoint();
        p.set(VIEW, x, y, z, 400, 200);
        return p;
    }

    @Test
    void pointsAheadLandWhereTheWorldShowsThem() {
        ScreenPoint middle = at(0, 0, -10);
        assertTrue(middle.inside(400, 200, 0));
        assertEquals(200, middle.x, 0.01);
        assertEquals(100, middle.y, 0.01);
        ScreenPoint p = at(5, 5, -10);
        assertEquals(250, p.x, 0.01);
        assertEquals(50, p.y, 0.01);
        assertFalse(at(30, 0, -10).inside(400, 200, 0), "in front, but past the edge");
    }

    @Test
    void theWayToTurnIsRightBehindTheCameraToo() {
        for (float z : new float[]{-1, 0, 1, 50}) {
            ScreenPoint right = at(40, 0, z);
            right.toEdge(20, 20, 380, 180, 200, 100);
            assertEquals(380, right.x, 0.01);
            assertEquals(100, right.y, 0.01);
            assertTrue(at(0, 40, z).dirY < -0.99f, "up");
        }
        ScreenPoint behind = at(0, 0, 10);
        assertFalse(behind.ahead);
        behind.toEdge(20, 20, 380, 180, 200, 100);
        assertEquals(180, behind.y, 0.01, "straight behind: down");
        ScreenPoint corner = at(40, -40, 1);
        corner.toEdge(20, 20, 380, 180, 200, 100);
        assertTrue(corner.x > 200 && corner.x <= 380.01 && Math.abs(corner.y - 180) < 0.01);
    }
}
