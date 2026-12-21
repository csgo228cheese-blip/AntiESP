package dev.serverdev.vision.api;

import org.bukkit.World;

/**
 * Shared world occlusion contract exposed through Bukkit's {@code ServicesManager}.
 *
 * <p>AntiESP registers its voxel occlusion engine as this service so that sibling visibility modules
 * (AntiFreecam, ore/terrain masking) can query the same block-shape occlusion data instead of
 * building a second cache. The interface deliberately depends only on the Bukkit API so any plugin can
 * compile against it.
 *
 * <p>Threading: all methods must be called from the server main thread. The service is read-only for
 * consumers; invalidation methods exist for producers that modify blocks outside of Bukkit events.
 */
public interface WorldVisibilityService {
    /** Stable engine identifier; consumers can log it for diagnostics. */
    String ENGINE_ID = "serverdev-voxel-occlusion/1";

    /** @return {@link #ENGINE_ID} of the concrete implementation. */
    String engineId();

    /**
     * Traces the segment from (x0,y0,z0) to (x1,y1,z1) against opaque block shapes.
     *
     * @return true if any occluder lies between the two points; strict endpoint handling tests the
     *         start cell and the target's own cell, ignoring only hits at the exact endpoint
     */
    boolean isOccluded(World world, double x0, double y0, double z0, double x1, double y1, double z1);

    /** Convenience inverse of {@link #isOccluded}. */
    default boolean hasLineOfSight(World world, double x0, double y0, double z0, double x1, double y1, double z1) {
        return !isOccluded(world, x0, y0, z0, x1, y1, z1);
    }

    /**
     * @return parameter t in (0, 1] of the first occluder hit along the segment, or -1 if the segment is clear
     */
    double firstHit(World world, double x0, double y0, double z0, double x1, double y1, double z1);

    /** @return true if the point lies inside an occluding block shape (full cube or partial shape) */
    boolean isPointOccluded(World world, double x, double y, double z);

    /**
     * Marks a single block as changed. Call this from any block-mutation path that does not go through
     * the Bukkit block events (WorldEdit/FAWE, /setblock, custom physics) so both plugins see the change.
     */
    void invalidateBlock(World world, int x, int y, int z);

    /** Drops all cached occlusion data of a chunk (unload, bulk edits). */
    default void invalidateChunk(World world, int chunkX, int chunkZ) {
    }

    /**
     * Monotonic counter bumped on every invalidation for the world. Consumers caching derived data can
     * compare it to detect stale entries.
     */
    long version(World world);
}
