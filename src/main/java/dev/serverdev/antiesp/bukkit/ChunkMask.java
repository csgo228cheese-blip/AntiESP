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
    private long surfaceBuiltAt;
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
        surfaceHeights = null;
    }

    /** Highest non-air block Y per column (world Y), built lazily and refreshed on the section TTL. */
    int surfaceY(int localX, int localZ) {
        long now = cache.currentTick();
        int[] heights = surfaceHeights;
        if (heights == null) {
            heights = buildSurface();
            surfaceHeights = heights;
            surfaceBuiltAt = now;
        } else {
            long ttl = cache.ttlTicks();
            if (ttl > 0 && now - surfaceBuiltAt >= ttl) {
                heights = buildSurface();
                surfaceHeights = heights;
                surfaceBuiltAt = now;
            }
        }
        lastUsedTick = now;
        return heights[(localZ << 4) | localX];
    }

    private int[] buildSurface() {
        int[] heights = new int[256];
        int floor = world.getMinHeight() - 1;
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            Arrays.fill(heights, floor);
            return heights;
        }
        for (int lz = 0; lz < 16; lz++) {
            int worldZ = (chunkZ << 4) + lz;
            for (int lx = 0; lx < 16; lx++) {
                int worldX = (chunkX << 4) + lx;
                heights[(lz << 4) | lx] = world.getHighestBlockYAt(worldX, worldZ, HeightMap.WORLD_SURFACE);
            }
        }
        return heights;
    }

    SectionMask getOrBuild(int sectionY) {
        int idx = sectionY - minSectionY;
        if (idx < 0 || idx >= sections.length) return SectionMask.EMPTY;
        long now = cache.currentTick();
        SectionMask m = sections[idx];
        if (m != null) {
            long ttl = cache.ttlTicks();
            if (ttl > 0 && now - builtAt[idx] >= ttl) {
                // safety refresh: catches block changes made by paths that fire no Bukkit event
                cache.countTtlRebuild();
                m = buildSection(idx);
                sections[idx] = m;
                builtAt[idx] = now;
            }
            lastUsedTick = now;
            return m;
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

