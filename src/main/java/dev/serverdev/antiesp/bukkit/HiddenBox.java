package dev.serverdev.antiesp.bukkit;

/**
 * Immutable snapshot of a hidden entity's bounding box (plus leak-suppression radius) published to
 * the packet thread so that positional sounds/particles near hidden entities can be filtered without
 * touching Bukkit objects off the main thread.
 */
public final class HiddenBox {
    final double minX, minY, minZ, maxX, maxY, maxZ;

    HiddenBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public boolean containsExpanded(double x, double y, double z, double radius) {
        return x >= minX - radius && x <= maxX + radius
                && y >= minY - radius && y <= maxY + radius
                && z >= minZ - radius && z <= maxZ + radius;
    }
}
