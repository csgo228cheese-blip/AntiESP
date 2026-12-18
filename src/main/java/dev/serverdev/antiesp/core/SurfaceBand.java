package dev.serverdev.antiesp.core;

/**
 * Surface-band predicate: whether an entity's feet lie inside the top {@code layers} blocks of its
 * terrain column (the same band AntiFreecam keeps real around each column's highest non-air block).
 */
public final class SurfaceBand {
    private SurfaceBand() {
    }

    /**
     * @param surfaceY highest non-air block Y of the column, or {@code null} when unknown
     * @param feetY entity feet Y
     * @param layers band height in blocks; {@code <= 0} means an empty band
     */
    public static boolean contains(Integer surfaceY, double feetY, int layers) {
        if (surfaceY == null || layers <= 0) return false;
        return feetY >= surfaceY - layers + 1;
    }
}
