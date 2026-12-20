package dev.serverdev.antiesp.bukkit;

import dev.serverdev.vision.core.occlusion.SectionMask;
import dev.serverdev.antiesp.core.SectionMaskBuilder;
import dev.serverdev.vision.core.occlusion.VoxelBox;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.Arrays;

/**
 * Lazy, main-thread-only occlusion cache of one chunk. Every 16^3 section is built on first use from
 * the live world state; block changes mark the affected section dirty so it is rebuilt on next use.
 */
final class ChunkMask {
    private final BukkitOcclusionCache cache;
    private final World world;
    final int chunkX;
    final int chunkZ;
    private final int minSectionY;
    private final SectionMask[] sections;
    private final boolean[] dirty;
    private final long[] builtAt;
    private int[] surfaceHeights;
    private long[] surfaceBuiltAt;
    long lastUsedTick;

    ChunkMask(BukkitOcclusionCache cache, World world, int chunkX, int chunkZ) {
        this.cache = cache;
        this.world = world;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.minSectionY = world.getMinHeight() >> 4;
        int maxSectionY = (world.getMaxHeight() - 1) >> 4;
        int count = Math.max(1, maxSectionY - minSectionY + 1);
        this.sections = new SectionMask[count];
        this.dirty = new boolean[count];
        this.builtAt = new long[count];
        this.surfaceHeights = new int[256];
        this.surfaceBuiltAt = new long[256];
        Arrays.fill(this.surfaceHeights, Integer.MIN_VALUE);
    }

    int sectionCount() {
        return sections.length;
    }

    int minSectionY() {
        return minSectionY;
    }

    void markSectionDirty(int sectionY) {
        int idx = sectionY - minSectionY;
        if (idx >= 0 && idx < sections.length) {
            dirty[idx] = true;
            if (sections[idx] != null) sections[idx] = null;
        }
    }

    void markAllDirty() {
        for (int i = 0; i < sections.length; i++) {
            dirty[i] = true;
            sections[i] = null;
        }
    }

    void markSurfaceDirty() {
        Arrays.fill(surfaceHeights, Integer.MIN_VALUE);
    }

    /** Highest landscape block Y, computed lazily per column. */
    int surfaceY(int localX, int localZ) {
        int col = (localZ << 4) | localX;
        long now = cache.currentTick();
        int height = surfaceHeights[col];
        long ttl = cache.ttlTicks();
        if (height == Integer.MIN_VALUE || (ttl > 0 && now - surfaceBuiltAt[col] >= ttl)) {
            height = computeSurface(localX, localZ);
            surfaceHeights[col] = height;
            surfaceBuiltAt[col] = now;
        }
        lastUsedTick = now;
        return height;
    }

    private int computeSurface(int lx, int lz) {
        int floor = world.getMinHeight() - 1;
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            return floor;
        }
        int minY = world.getMinHeight();
        int worldX = (chunkX << 4) + lx;
        int worldZ = (chunkZ << 4) + lz;
        // OCEAN_FLOOR ignores water and non-solid plants; the loop also
        // skips tree parts so a canopy never becomes the surface.
        int y = world.getHighestBlockYAt(worldX, worldZ, HeightMap.OCEAN_FLOOR);
        while (y >= minY) {
            Material m = world.getBlockAt(worldX, y, worldZ).getType();
            if (m.isSolid() && !m.isAir() && !BlockOcclusionModel.isTree(m)) {
                break;
            }
            y--;
        }
        return y;
    }

    /** Incremental single-block update of an already built section mask. */
    void invalidateBlock(int x, int y, int z) {
        int lx = x & 15;
        int lz = z & 15;
        int col = (lz << 4) | lx;
        int height = surfaceHeights[col];
        if (height == Integer.MIN_VALUE || y >= height - 6) {
            surfaceHeights[col] = Integer.MIN_VALUE;
        }
        int idx = (y >> 4) - minSectionY;
        if (idx < 0 || idx >= sections.length) {
            return;
        }
        SectionMask current = sections[idx];
        if (current == null) {
            dirty[idx] = true;
            return;
        }
        Block block = world.getBlockAt(x, y, z);
        Material material = block.getType();
        int quick = BlockOcclusionModel.quickClassify(material);
        boolean full = false;
        VoxelBox[] boxes = null;
        if (quick == BlockOcclusionModel.KIND_FULL) {
            full = true;
        } else if (quick < 0) {
            BlockOcclusionModel.ShapeResult shape = BlockOcclusionModel.shapeOf(block, BlockOcclusionModel.scratch());
            if (shape.full) {
                full = true;
            } else if (!shape.none) {
                boxes = shape.boxes;
                shape.boxes = null;
            }
        }
        int local = SectionMask.index(lx, y & 15, lz);
        sections[idx] = current.withBlock(local, full, boxes);
        builtAt[idx] = cache.currentTick();
    }

    SectionMask getOrBuild(int sectionY) {
        int idx = sectionY - minSectionY;
        if (idx < 0 || idx >= sections.length) return SectionMask.EMPTY;
        long now = cache.currentTick();
        SectionMask m = sections[idx];
        if (m != null) {
            long ttl = cache.ttlTicks();
            if (ttl > 0 && now - builtAt[idx] >= ttl && cache.canBuildSection()) {
                // safety refresh: catches block changes made by paths that fire no Bukkit event
                cache.countTtlRebuild();
                m = buildSection(idx);
                sections[idx] = m;
                builtAt[idx] = now;
            }
            lastUsedTick = now;
            return m;
        }
        if (!cache.canBuildSection()) {
            return SectionMask.EMPTY;
        }
        m = buildSection(idx);
        sections[idx] = m;
        dirty[idx] = false;
        builtAt[idx] = now;
        lastUsedTick = now;
        cache.countSectionBuild();
        return m;
    }

    private SectionMask buildSection(int idx) {
        int sectionY = minSectionY + idx;
        int baseY = sectionY << 4;
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        if (baseY + 15 < minY || baseY >= maxY) return SectionMask.EMPTY;
        if (!world.isChunkLoaded(chunkX, chunkZ)) return SectionMask.EMPTY;
        Chunk chunk = world.getChunkAt(chunkX, chunkZ);
        SectionMaskBuilder builder = new SectionMaskBuilder();
        BlockOcclusionModel.ShapeResult shape = BlockOcclusionModel.scratch();
        int yStart = Math.max(baseY, minY);
        int yEnd = Math.min(baseY + 16, maxY);
        for (int y = yStart; y < yEnd; y++) {
            int ly = y - baseY;
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    Block block = chunk.getBlock(lx, y, lz);
                    Material material = block.getType();
                    int quick = BlockOcclusionModel.quickClassify(material);
                    if (quick == BlockOcclusionModel.KIND_NONE) continue;
                    if (quick == BlockOcclusionModel.KIND_FULL) {
                        builder.addFull(lx, ly, lz);
                        continue;
                    }
                    BlockOcclusionModel.shapeOf(block, shape);
                    if (shape.full) {
                        builder.addFull(lx, ly, lz);
                    } else if (!shape.none) {
                        VoxelBox[] boxes = shape.boxes;
                        builder.addPartial(lx, ly, lz, boxes);
                        shape.boxes = null;
                    }
                }
            }
        }
        return builder.build();
    }
}

