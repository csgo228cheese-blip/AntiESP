package dev.serverdev.antiesp.bukkit;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LosClusterCacheTest {
    private static LosClusterCache prepared(LosClusterCache cache, Object config, UUID world, long blockStamp,
                                            boolean strict, double ex, double ey, double ez,
                                            double yaw, double pitch, double vx, double vy, double vz,
                                            boolean f5) {
        cache.prepare(config, world, blockStamp, strict, ex, ey, ez, yaw, pitch, vx, vy, vz, f5);
        return cache;
    }

    @Test
    void sharesResultForSameHitboxWithinHalfBlock() {
        LosClusterCache cache = new LosClusterCache();
        Object config = new Object();
        UUID world = UUID.randomUUID();
        prepared(cache, config, world, 7L, true, 10, 65, 10, -90, 0, 0, 0, 0, true);
        assertNull(cache.find(0.6, 1.95, 5, 64, 5));
        cache.add(0.6, 1.95, 5, 64, 5, false, false);
        assertNotNull(cache.find(0.6, 1.95, 5.49, 64, 5), "0.49 blocks away shares the result");
        assertNull(cache.find(0.6, 1.95, 5.51, 64, 5), "0.51 blocks away must be tested separately");
        assertNull(cache.find(0.61, 1.95, 5, 64, 5), "different hitbox width is not shared");
        assertNull(cache.find(0.6, 1.8, 5, 64, 5), "different hitbox height is not shared");
        assertNotNull(cache.find(0.6, 1.95, 5, 64.5, 5), "vertical 0.5 boundary stays within the radius");

        LosClusterCache.Decision decision = cache.find(0.6, 1.95, 5, 64, 5);
        assertFalse(decision.visible);
        assertFalse(decision.predictedVisible);
    }

    @Test
    void keepsEntriesWhileViewAndOccludersAreUnchanged() {
        LosClusterCache cache = new LosClusterCache();
        Object config = new Object();
        UUID world = UUID.randomUUID();
        prepared(cache, config, world, 7L, true, 10, 65, 10, -90, 0, 0, 0, 0, true);
        cache.add(0.6, 1.95, 5, 64, 5, true, false);

        assertTrue(cache.prepare(config, world, 7L, true, 10.00001, 65, 10, -90, 0, 0, 0, 0, true));
        assertNotNull(cache.find(0.6, 1.95, 5, 64, 5), "same view keeps the cached cluster");

        assertFalse(cache.prepare(config, world, 8L, true, 10, 65, 10, -90, 0, 0, 0, 0, true),
                "a block change invalidates the cache");
        assertNull(cache.find(0.6, 1.95, 5, 64, 5));

        cache.add(0.6, 1.95, 5, 64, 5, true, false);
        assertFalse(cache.prepare(config, world, 8L, true, 10, 65, 10, -89, 0, 0, 0, 0, true),
                "F5 yaw change invalidates the cache when third-person is enabled");
        assertNull(cache.find(0.6, 1.95, 5, 64, 5));

        assertFalse(cache.prepare(config, world, 8L, true, 10, 65, 10, -40, 20, 0, 0, 0, false),
                "switching F5 off resets the cache");
        cache.add(0.6, 1.95, 5, 64, 5, true, false);
        assertTrue(cache.prepare(config, world, 8L, true, 10, 65, 10, -41, 21, 0, 0, 0, false),
                "yaw is irrelevant without third-person cameras");
        assertNotNull(cache.find(0.6, 1.95, 5, 64, 5));
        assertFalse(cache.prepare(new Object(), world, 8L, true, 10, 65, 10, -41, 21, 0, 0, 0, false),
                "a config reload invalidates the cache");
    }

    @Test
    void viewMovementAndClearInvalidate() {
        LosClusterCache cache = new LosClusterCache();
        Object config = new Object();
        UUID world = UUID.randomUUID();
        prepared(cache, config, world, 1L, true, 0, 64, 0, 0, 0, 0, 0, 0, false);
        cache.add(0.6, 1.8, 5, 64, 5, true, false);
        assertFalse(cache.prepare(config, world, 1L, true, 0.01, 64, 0, 0, 0, 0, 0, 0, false));
        cache.add(0.6, 1.8, 5, 64, 5, true, false);
        assertFalse(cache.prepare(config, world, 1L, true, 0, 64, 0, 0, 0, 0.01, 0, 0, false),
                "observer velocity feeds prediction so it must invalidate");
        cache.add(0.6, 1.8, 5, 64, 5, true, false);
        cache.clear();
        assertNull(cache.find(0.6, 1.8, 5, 64, 5));
        assertSame(cache, cache);
    }
}
