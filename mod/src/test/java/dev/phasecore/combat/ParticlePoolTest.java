package dev.phasecore.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** At most 96 particles, slots are reused, and the path depends on the real time only. */
class ParticlePoolTest {
    private static int spawn(ParticlePool pool, double now, float lifeMs) {
        return pool.spawn(now, 0, 64, 0, 1f, 2f, 0f, 4f, 2f, lifeMs, 0.1f, 0, 0xFFFFFFFF, 0.5f);
    }

    @Test
    void theCapacityNeverExceedsTheLimit() {
        assertEquals(ParticlePool.MAX, new ParticlePool(1000).capacity());
        assertEquals(96, ParticlePool.MAX);
        assertEquals(1, new ParticlePool(0).capacity());
        ParticlePool pool = new ParticlePool(ParticlePool.MAX);
        for (int i = 0; i < 500; i++) {
            spawn(pool, 0, 1000);
        }
        assertEquals(ParticlePool.MAX, pool.live(1));
    }

    @Test
    void aFullPoolGivesTheOldestSlotAway() {
        ParticlePool pool = new ParticlePool(4);
        int first = spawn(pool, 0, 1000);
        spawn(pool, 1, 1000);
        spawn(pool, 2, 1000);
        spawn(pool, 3, 1000);
        int fifth = spawn(pool, 4, 1000);
        assertEquals(first, fifth, "the oldest particle made room");
        assertEquals(4, pool.live(5));
        assertEquals(4.0, pool.born(fifth));
    }

    @Test
    void deadParticlesFreeTheirSlots() {
        ParticlePool pool = new ParticlePool(3);
        int a = spawn(pool, 0, 100);
        spawn(pool, 0, 1000);
        assertTrue(pool.alive(a, 99));
        assertFalse(pool.alive(a, 100));
        assertEquals(1, pool.live(150));
        int c = spawn(pool, 150, 1000);
        assertEquals(a, c, "the first free slot is taken before any live one");
        pool.clear();
        assertEquals(0, pool.live(150));
    }

    @Test
    void motionIsAFormulaOfTime() {
        ParticlePool pool = new ParticlePool(2);
        int i = pool.spawn(1000, 10, 64, -5, 2f, 3f, 0f, 4f, 0f, 2000, 0.1f, 1, 0xFFFFFFFF, 0f);
        assertEquals(10.0, pool.x(i, 1000), 1e-9);
        assertEquals(12.0, pool.x(i, 2000), 1e-5, "no drag: straight on");
        assertEquals(64 + 3 - 2, pool.y(i, 2000), 1e-5, "gravity pulls down by g t^2 / 2");
        assertEquals(-5.0, pool.z(i, 2000), 1e-9);
        assertEquals(3f - 4f, pool.speedY(i, 2000), 1e-5f);
        int j = pool.spawn(1000, 0, 0, 0, 1f, 0f, 0f, 0f, 2f, 2000, 0.1f, 0, 0xFFFFFFFF, 0f);
        float far = (float) pool.x(j, 2999);
        assertTrue(far < 0.5f, "drag stops the particle near 1 / drag: " + far);
        assertEquals(pool.x(j, 1500), pool.x(j, 1500), "the same time gives the same place");
        assertEquals(0.5f, pool.progress(j, 2000), 1e-6f);
        assertEquals(0f, ParticlePool.travel(0f, 2f), 1e-6f);
        assertEquals(1.5f, ParticlePool.travel(1.5f, 0f), 1e-6f);
    }
}
