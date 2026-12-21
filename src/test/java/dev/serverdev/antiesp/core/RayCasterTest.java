package dev.serverdev.antiesp.core;

import dev.serverdev.vision.core.occlusion.LineOfSightTester;
import dev.serverdev.vision.core.occlusion.RayCaster;
import dev.serverdev.vision.core.occlusion.VoxelBox;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RayCasterTest {

    @Test
    void clearWorldIsClear() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld().build();
        assertEquals(-1.0, RayCaster.trace(w, 0.5, 64.5, 0.5, 40.5, 64.5, 0.5));
        assertTrue(RayCaster.isClear(w, 0.5, 64.5, 0.5, 40.5, 64.5, 0.5));
    }

    @Test
    void fullWallStopsRay() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        // wall at x = 5, all y/z around
        w.wall(5, 60, -5, 5, 70, 5).build();
        double t = RayCaster.trace(w, 0.5, 64.5, 0.5, 10.5, 64.5, 0.5);
        assertTrue(t > 0, "wall must block");
        // entering cell x=5 at distance 4.5 from x=0.5 over 10 blocks -> t = 0.45
        assertEquals(0.45, t, 1e-9);
        assertTrue(RayCaster.isClear(w, 0.5, 64.5, 0.5, 4.99, 64.5, 0.5));
    }

    @Test
    void startAndEndCellsAreTestedUnlessLegacyEndExclusionIsRequested() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.full(0, 64, 0);   // eye cell: eye inside a solid block cannot see out
        w.full(3, 64, 0);   // target cell
        w.build();
        assertTrue(RayCaster.trace(w, 0.5, 64.5, 0.5, 3.5, 64.5, 0.5) >= 0);
        // strict mode tests the target cell too: a block there is not ignored
        CoreTestSupport.TestWorld w2 = new CoreTestSupport.TestWorld();
        w2.full(3, 64, 0).build();
        assertFalse(RayCaster.isClear(w2, 0.5, 64.5, 0.5, 3.5, 64.5, 0.5));
        // explicit legacy opt-out restores target-cell exclusion
        assertTrue(RayCaster.isClear(w2, 0.5, 64.5, 0.5, 3.5, 64.5, 0.5, false));
    }

    @Test
    void sameCellOccluderBlocksEvenForShortRays() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.partial(0, 64, 0, new VoxelBox(0.2, 0.0, 0.0, 0.8, 1.0, 1.0)).build();
        assertTrue(RayCaster.trace(w, 0.1, 64.5, 0.5, 0.9, 64.5, 0.5) >= 0);
        assertTrue(RayCaster.isClear(w, 0.1, 64.5, 0.5, 0.15, 64.5, 0.5));
    }

    @Test
    void partialOccluderAheadInsideStartCellBlocks() {
        // third-person camera case: camera at x=0.15 in block 0, wall post at local x 0.25..0.75
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.partial(0, 64, 0, new VoxelBox(0.25, 0, 0.25, 0.75, 1, 0.75)).build();
        assertTrue(RayCaster.trace(w, 0.15, 64.5, 0.5, 5.0, 64.5, 0.5) > 0);
        // a ray that starts in the same cell but leaves before reaching the post is clear
        assertTrue(RayCaster.isClear(w, 0.15, 64.5, 0.5, 0.15, 64.5, 0.5 + 0.1));
    }

    @Test
    void slabBlocksLowRayButNotHighRay() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.partial(5, 64, 0, new VoxelBox(0, 0, 0, 1, 0.5, 1)).build();
        // low ray at y = 64.2 must hit the bottom slab
        assertTrue(RayCaster.trace(w, 0.5, 64.2, 0.5, 8.5, 64.2, 0.5) > 0);
        // ray at y = 64.75 passes above the slab
        assertEquals(-1.0, RayCaster.trace(w, 0.5, 64.75, 0.5, 8.5, 64.75, 0.5));
    }

    @Test
    void stairShapeOccludesOnlyItsSide() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        // stair: lower half full, upper half only z in [0, 0.5) (upper box exists only at one side)
        w.partial(5, 64, 0,
                new VoxelBox(0, 0, 0, 1, 0.5, 1),
                new VoxelBox(0, 0.5, 0, 1, 1, 0.5)).build();
        assertTrue(RayCaster.trace(w, 0.5, 64.8, 0.75, 8.5, 64.8, 0.75) < 0, "passes beside the upper step");
        assertTrue(RayCaster.trace(w, 0.5, 64.8, 0.25, 8.5, 64.8, 0.25) > 0, "blocked by upper step");
        assertTrue(RayCaster.trace(w, 0.5, 64.25, 0.75, 8.5, 64.25, 0.75) > 0, "blocked by lower half");
    }

    @Test
    void verticalRayHitsBlock() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.full(0, 60, 0).build();
        double t = RayCaster.trace(w, 0.5, 70.5, 0.5, 0.5, 50.5, 0.5);
        assertTrue(t > 0);
        // enters cell y=60 at y=61 -> distance 9.5 of 20
        assertEquals(9.5 / 20.0, t, 1e-9);
    }

    @Test
    void diagonalRayThroughDiagonalBlocks() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        // blocks along the diagonal x=z at (5,5) and (6,6) -> a ray exactly on the diagonal grazes both
        w.full(5, 64, 5).build();
        double t = RayCaster.trace(w, 0.5, 64.5, 0.5, 10.5, 64.5, 10.5);
        assertTrue(t > 0, "diagonal ray must hit the corner block");
    }

    @Test
    void sectionBoundariesAreCrossed() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
        w.full(-1, 64, -1).build();
        assertTrue(RayCaster.trace(w, 0.5, 64.5, 0.5, -3.5, 64.5, -3.5) > 0);
    }

    @Test
    void outOfHeightIsTreatedAsAir() {
        CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld().build();
        assertTrue(RayCaster.isClear(w, 0.5, 400.5, 0.5, 5.5, 400.5, 0.5));
        assertTrue(RayCaster.isClear(w, 0.5, -400.5, 0.5, 5.5, -400.5, 0.5));
    }

    @Test
    void voxelBoxClipValues() {
        VoxelBox b = new VoxelBox(0.25, 0, 0.25, 0.75, 1, 0.75);
        assertEquals(0.25, b.clip(0, 0, 0, 0.0, 0.5, 0.5, 1.0, 0.5, 0.5, 1.0), 1e-9);
        assertEquals(-1.0, b.clip(0, 0, 0, 0.0, 0.5, 0.0, 1.0, 0.5, 0.0, 1.0));
        // parallel to slab at the exact border counts as hit (conservative)
        assertTrue(b.clip(0, 0, 0, 0.25, 0.5, 0.0, 0.25, 0.5, 1.0, 1.0) >= 0);
    }

    /**
     * Property test: on random block layouts, whenever the DDA reports a hit at t, the point slightly
     * after t must be inside an occluder; whenever it reports clear, dense sampling along the segment
     * must never find an interior point inside an occluder (allowing a small boundary epsilon).
     */
    @Test
    void randomizedAgainstDenseSampling() {
        Random rnd = new Random(1234567L);
        for (int iter = 0; iter < 300; iter++) {
            CoreTestSupport.TestWorld w = new CoreTestSupport.TestWorld();
            for (int i = 0; i < 60; i++) {
                int x = rnd.nextInt(12) - 6;
                int y = 60 + rnd.nextInt(8);
                int z = rnd.nextInt(12) - 6;
                if (rnd.nextInt(3) == 0) {
                    // random partial box
                    double a = rnd.nextDouble() * 0.5, b2 = rnd.nextDouble() * 0.5;
                    double c = rnd.nextDouble() * 0.5, d = rnd.nextDouble() * 0.5;
                    w.partial(x, y, z, new VoxelBox(a, b2, c, Math.min(1, a + 0.5), Math.min(1, b2 + 0.5), Math.min(1, c + 0.5)));
                } else {
                    w.full(x, y, z);
                }
            }
            w.build();
            double x0 = -4 + rnd.nextDouble() * 8, y0 = 62 + rnd.nextDouble() * 4, z0 = -4 + rnd.nextDouble() * 8;
            double x1 = -4 + rnd.nextDouble() * 8, y1 = 62 + rnd.nextDouble() * 4, z1 = -4 + rnd.nextDouble() * 8;
            double t = RayCaster.trace(w, x0, y0, z0, x1, y1, z1);
            if (t >= 0) {
                // a point just after the hit must be inside an occluder, or the ray grazed a boundary
                double tt = Math.min(1.0, t + 1e-4);
                double px = x0 + (x1 - x0) * tt, py = y0 + (y1 - y0) * tt, pz = z0 + (z1 - z0) * tt;
                boolean inside = LineOfSightTester.isPointOccluded(w, px, py, pz);
                if (!inside) {
                    // allow grazing: one of the 6 axis-neighbours offset by tiny epsilon is inside
                    double e = 1e-3;
                    boolean near = LineOfSightTester.isPointOccluded(w, px, py + e, pz)
                            || LineOfSightTester.isPointOccluded(w, px, py - e, pz)
                            || LineOfSightTester.isPointOccluded(w, px + e, py, pz)
                            || LineOfSightTester.isPointOccluded(w, px - e, py, pz)
                            || LineOfSightTester.isPointOccluded(w, px, py, pz + e)
                            || LineOfSightTester.isPointOccluded(w, px, py, pz - e);
                    assertTrue(near, "hit at t=" + t + " is not near any occluder (iter " + iter + ")");
                }
            } else {
                // clear: no interior sample may be strictly inside an occluder
                int steps = 800;
                for (int s = 1; s < steps; s++) {
                    double tt = s / (double) steps;
                    double px = x0 + (x1 - x0) * tt, py = y0 + (y1 - y0) * tt, pz = z0 + (z1 - z0) * tt;
                    int bx = RayCaster.fastFloor(px), by = RayCaster.fastFloor(py), bz = RayCaster.fastFloor(pz);
                    if (bx == RayCaster.fastFloor(x1) && by == RayCaster.fastFloor(y1) && bz == RayCaster.fastFloor(z1)) continue;
                    if (bx == RayCaster.fastFloor(x0) && by == RayCaster.fastFloor(y0) && bz == RayCaster.fastFloor(z0)) continue;
                    if (LineOfSightTester.isPointOccluded(w, px, py, pz)) {
                        // ignore samples within 2e-3 of a block face (grazing)
                        double fx = px - Math.floor(px), fy = py - Math.floor(py), fz = pz - Math.floor(pz);
                        double m = 2e-3;
                        boolean nearFace = fx < m || fx > 1 - m || fy < m || fy > 1 - m || fz < m || fz > 1 - m;
                        assertTrue(nearFace, "clear ray crosses occluder interior at t=" + tt + " iter " + iter);
                    }
                }
            }
        }
    }
}
