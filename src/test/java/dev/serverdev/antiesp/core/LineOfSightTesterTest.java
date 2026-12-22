package dev.serverdev.antiesp.core;

import dev.serverdev.vision.core.occlusion.LineOfSightTester;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LineOfSightTesterTest {

    @Test
    void centreBlockedButPeekingEdgeVisible() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        // a 1x3x1 pillar at x=4,z=0 blocking the view to the box centre from the eye at (0.5, 65.0, 0.5)
        w.wall(4, 64, 0, 4, 66, 0).build();
        // target centre directly behind the pillar, half width 0.3 -> fully blocked
        assertTrue(LineOfSightTester.anySampleClear(w, 0.5, 65.0, 0.5, 8.2, 64.0, 0.2, 8.8, 65.8, 0.8) < 0);
        // move target sideways so its silhouette peeks around the pillar's edge (z < 0)
        assertTrue(LineOfSightTester.anySampleClear(w, 0.5, 65.0, 0.5, 8.9, 64.0, -0.9, 9.5, 65.8, -0.3) > 0);
    }

    @Test
    void narrowFloorOpeningRevealsTargetFeet() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        // Wall at x=5 with a 1x1 hole at floor level; a tall target behind it is
        // visible only through the bottom sliver of the hole.
        for (int y = 61; y <= 69; y++) {
            for (int z = -4; z <= 4; z++) {
                if (y == 64 && z == 0) continue;
                w.full(5, y, z);
            }
        }
        w.build();
        assertTrue(LineOfSightTester.anySampleClear(w, 2.5, 65.62, 0.5,
                8.2, 64.0, 0.2, 8.8, 65.8, 0.8) > 0,
                "the visible bottom sliver through the 1x1 opening must reveal the target");
    }

    @Test
    void camerasAreClippedByWalls() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.full(0, 65, -2).build(); // wall 2 blocks behind the eye (same y cell as the eye)
        double[] out = new double[3];
        // eye at z=0.5 looking +z; back camera goes -z and should stop 0.1 before the wall face at z=-1
        assertTrue(LineOfSightTester.clipCamera(w, 0.5, 65.5, 0.5, 0, 0, -1, 4.0, 0.1, out));
        assertEquals(0.5 - 1.4, out[2], 1e-9);
        // no wall: full 4 blocks back
        CoreTestSupport.TestWorld empty = new CoreTestSupport.TestWorld().build();
        assertTrue(LineOfSightTester.clipCamera(empty, 0.5, 65.5, 0.5, 0, 0, -1, 4.0, 0.1, out));
        assertEquals(0.5 - 4.0, out[2], 1e-9);
        // wall immediately behind: face at z=0.0, camera at distance 0.4
        CoreTestSupport.TestWorld close = new CoreTestSupport.TestWorld();
        close.full(0, 65, -1);
        close.build();
        assertTrue(LineOfSightTester.clipCamera(close, 0.5, 65.5, 0.5, 0, 0, -1, 4.0, 0.1, out));
        assertEquals(0.4, 0.5 - out[2], 1e-9);
    }
}
