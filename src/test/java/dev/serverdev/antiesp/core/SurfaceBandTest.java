package dev.serverdev.antiesp.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceBandTest {
    @Test
    void standingOnSurfaceIsInBand() {
        assertTrue(SurfaceBand.contains(63, 64.0, 5));
    }

    @Test
    void blockInsideTopLayersIsInBand() {
        assertTrue(SurfaceBand.contains(63, 60.0, 5));
        assertTrue(SurfaceBand.contains(63, 63.0, 5), "feet inside the surface block itself still qualify");
    }

    @Test
    void exactlyAtBoundaryIsInBandAndOneBelowIsNot() {
        // surface 63, 5 layers -> band covers y 59..63 plus the air block above at 64
        assertTrue(SurfaceBand.contains(63, 59.0, 5));
        assertFalse(SurfaceBand.contains(63, 58.99, 5));
        assertFalse(SurfaceBand.contains(63, 58.0, 5));
    }

    @Test
    void caveBelowBandIsNotInBand() {
        assertFalse(SurfaceBand.contains(63, 30.0, 5));
        assertFalse(SurfaceBand.contains(63, 20.0, 5));
    }

    @Test
    void negativeYColumnsWork() {
        // surface -10, 5 layers -> threshold -14
        assertTrue(SurfaceBand.contains(-10, -14.0, 5));
        assertTrue(SurfaceBand.contains(-10, -9.0, 5));
        assertFalse(SurfaceBand.contains(-10, -15.0, 5));
        // empty column floor (minHeight - 1)
        assertTrue(SurfaceBand.contains(-65, -64.0, 5));
        assertFalse(SurfaceBand.contains(-65, -80.0, 5));
    }

    @Test
    void nullSurfaceIsNotInBand() {
        assertFalse(SurfaceBand.contains(null, 64.0, 5));
    }

    @Test
    void emptyOrNegativeBandIsNotInBand() {
        assertFalse(SurfaceBand.contains(63, 64.0, 0));
        assertFalse(SurfaceBand.contains(63, 64.0, -1));
    }
}
