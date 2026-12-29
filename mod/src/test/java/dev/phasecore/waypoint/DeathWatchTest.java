package dev.phasecore.waypoint;

import dev.phasecore.waypoint.DeathWatch.Spot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a death counts, and when the player is back at its place. */
class DeathWatchTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final Spot SPAWN = new Spot(0, 64, 0, OVERWORLD);
    private static final Spot CAVE = new Spot(200, 12, -40, OVERWORLD);
    private static final Spot OLD = new Spot(9, 9, 9, OVERWORLD);

    private final DeathWatch watch = new DeathWatch();

    private void live(int ticks, Spot here, Spot last) {
        for (int i = 0; i < ticks; i++) {
            assertNull(watch.tick(false, here, last));
        }
    }

    @Test
    void aDeathIsCountedOnceWhereThePlayerStood() {
        live(30, CAVE, OLD);
        assertEquals(CAVE, watch.tick(true, CAVE, OLD));
        assertNull(watch.tick(true, CAVE, OLD));
        // the server names the same death at the respawn, a block off
        live(30, SPAWN, new Spot(200, 11, -40, OVERWORLD));
        // the second one on the same block
        assertEquals(CAVE, watch.tick(true, CAVE, new Spot(200, 11, -40, OVERWORLD)));
    }

    @Test
    void anInstantRespawnIsToldByTheServer() {
        live(30, CAVE, null);
        assertEquals(CAVE, watch.tick(false, SPAWN, CAVE));
        live(5, SPAWN, CAVE);
    }

    @Test
    void anOldDeathOfAnotherSessionIsNotNew() {
        live(30, SPAWN, OLD);
        watch.reset();
        // joined on the death screen
        assertNull(watch.tick(true, CAVE, CAVE));
        live(30, SPAWN, CAVE);
        watch.reset();
        // the same, but the health arrives two ticks later
        live(2, CAVE, CAVE);
        assertNull(watch.tick(true, CAVE, CAVE));
        live(30, SPAWN, CAVE);
    }

    @Test
    void aDeathInTheFirstSecondIsToldAtTheRespawn() {
        live(5, CAVE, OLD);
        assertNull(watch.tick(true, CAVE, OLD));
        assertEquals(CAVE, watch.tick(false, SPAWN, CAVE));
        live(30, SPAWN, CAVE);
    }

    @Test
    void theWayEndsNearThePlace() {
        DeathPoint death = new DeathPoint(200, 12, -40, OVERWORLD, 1);
        live(30, SPAWN, null);
        assertFalse(watch.reached(death, SPAWN));
        assertTrue(watch.reached(death, new Spot(203, 10, -40, OVERWORLD)));
        assertFalse(watch.reached(death, new Spot(200, 20, -40, OVERWORLD)), "right above it is not there yet");
        assertFalse(watch.reached(death, new Spot(200, 12, -40, "minecraft:the_nether")));
        watch.tick(true, CAVE, null);
        assertFalse(watch.reached(death, CAVE), "still lying there");
        live(3, CAVE, null);
        assertFalse(watch.reached(death, CAVE), "the position right after a respawn is not trusted");
    }
}
