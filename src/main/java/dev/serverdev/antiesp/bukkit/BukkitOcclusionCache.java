package dev.serverdev.antiesp.bukkit;

import dev.serverdev.vision.core.util.Long2ObjectMap;
import dev.serverdev.vision.core.occlusion.OcclusionSource;
import dev.serverdev.vision.core.occlusion.RayCaster;
import dev.serverdev.vision.core.occlusion.SectionMask;
import dev.serverdev.vision.api.WorldVisibilityService;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Main-thread occlusion cache shared by AntiESP and published as {@link WorldVisibilityService}.
 * Only the server main thread may call any method.
 */
public final class BukkitOcclusionCache implements WorldVisibilityService {
    private static final class WorldCache {
        final World world;
        final Long2ObjectMap<ChunkMask> chunks = new Long2ObjectMap<>(64);
        final WorldSource source;
        long version;

        WorldCache(BukkitOcclusionCache owner, World world) {
            this.world = world;
            this.source = new WorldSource(owner, this);
        }
    }

    private static final class WorldSource implements OcclusionSource {
        private final BukkitOcclusionCache cache;
        private final WorldCache wc;

        WorldSource(BukkitOcclusionCache cache, WorldCache wc) {
            this.cache = cache;
            this.wc = wc;
        }

        @Override
        public SectionMask section(int sectionX, int sectionY, int sectionZ) {
            return cache.section(wc, sectionX, sectionY, sectionZ);
        }
    }

    private final Map<UUID, WorldCache> worlds = new HashMap<>();
    private volatile long ttlTicks;
    private LongSupplier tickSource = () -> 0L;
    private int sectionBuildBudget = Integer.MAX_VALUE;
    private boolean budgetExceeded;

    // diagnostics
    private long sectionBuilds;
    private long ttlRebuilds;
    private long chunkEvictions;

    public BukkitOcclusionCache(long ttlTicks) {
        this.ttlTicks = ttlTicks;
    }

    public void setTickSource(LongSupplier tickSource) {
        this.tickSource = tickSource;
    }

    public void setTtlTicks(long ttlTicks) {
        this.ttlTicks = ttlTicks;
    }

    /** Limits how many new 16^3 occlusion sections one evaluation pass may build. */
    void beginPass(int maxSections) {
        sectionBuildBudget = Math.max(1, maxSections);
        budgetExceeded = false;
    }

    void endPass() {
        sectionBuildBudget = Integer.MAX_VALUE;
        budgetExceeded = false;
    }

    boolean canBuildSection() {
        if (sectionBuildBudget > 0) {
            sectionBuildBudget--;
            return true;
        }
        budgetExceeded = true;
        return false;
    }

    /** True when a section build was refused during the current pass; resets the flag. */
    boolean consumeBudgetExceeded() {
        boolean value = budgetExceeded;
        budgetExceeded = false;
        return value;
    }

    /** Drops all cached occlusion data of the world (version is bumped so consumers refresh). */
    public void invalidateWorld(World world) {
        if (world == null) return;
        WorldCache wc = cacheFor(world);
        wc.version++;
        wc.chunks.clear();
    }

    long currentTick() {
        return tickSource.getAsLong();
    }

    long ttlTicks() {
        return ttlTicks;
    }

    void countSectionBuild() {
        sectionBuilds++;
    }

    void countTtlRebuild() {
        ttlRebuilds++;
    }

    public long sectionBuilds() {
        return sectionBuilds;
    }

    public long ttlRebuilds() {
        return ttlRebuilds;
    }

    public long chunkEvictions() {
        return chunkEvictions;
    }

    public int cachedChunks() {
        int n = 0;
        for (WorldCache wc : worlds.values()) n += wc.chunks.size();
        return n;
    }

    private WorldCache cacheFor(World world) {
        return worlds.computeIfAbsent(world.getUID(), k -> new WorldCache(this, world));
    }

    /** Occlusion source for the given world (lazily builds sections from live blocks). */
    public OcclusionSource source(World world) {
        return cacheFor(world).source;
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /**
     * Highest non-air block Y at the column (WORLD_SURFACE heightmap), cached per chunk with the
     * section TTL and invalidated on block changes/chunk unload. Returns null if the chunk is not loaded.
     */
    public Integer surfaceY(World world, int blockX, int blockZ) {
        if (world == null) return null;
        WorldCache wc = cacheFor(world);
        int cx = blockX >> 4;
        int cz = blockZ >> 4;
        long key = chunkKey(cx, cz);
        ChunkMask mask = wc.chunks.get(key);
        if (mask == null) {
            if (!wc.world.isChunkLoaded(cx, cz)) return null;
            mask = new ChunkMask(this, wc.world, cx, cz);
            wc.chunks.put(key, mask);
        }
        return mask.surfaceY(blockX & 15, blockZ & 15);
    }

    private SectionMask section(WorldCache wc, int cx, int sy, int cz) {
        long key = chunkKey(cx, cz);
        ChunkMask mask = wc.chunks.get(key);
        if (mask == null) {
            if (!wc.world.isChunkLoaded(cx, cz)) {
                return SectionMask.EMPTY;
            }
            mask = new ChunkMask(this, wc.world, cx, cz);
            wc.chunks.put(key, mask);
        }
        return mask.getOrBuild(sy);
    }

    // ------------------------------------------------------------------ WorldVisibilityService

    @Override
    public String engineId() {
        return ENGINE_ID;
    }

    @Override
    public boolean isOccluded(World world, double x0, double y0, double z0, double x1, double y1, double z1) {
        if (world == null) return false;
        return RayCaster.trace(cacheFor(world).source, x0, y0, z0, x1, y1, z1) >= 0.0;
    }

    @Override
    public double firstHit(World world, double x0, double y0, double z0, double x1, double y1, double z1) {
        if (world == null) return -1.0;
        return RayCaster.trace(cacheFor(world).source, x0, y0, z0, x1, y1, z1);
    }

    @Override
    public boolean isPointOccluded(World world, double x, double y, double z) {
        if (world == null) return false;
        return dev.serverdev.vision.core.occlusion.LineOfSightTester.isPointOccluded(cacheFor(world).source, x, y, z);
    }

    @Override
    public void invalidateBlock(World world, int x, int y, int z) {
        if (world == null) return;
        WorldCache wc = cacheFor(world);
        wc.version++;
        ChunkMask mask = wc.chunks.get(chunkKey(x >> 4, z >> 4));
        if (mask != null) {
            mask.invalidateBlock(x, y, z);
        }
    }

    @Override
    public void invalidateChunk(World world, int chunkX, int chunkZ) {
        if (world == null) return;
        WorldCache wc = cacheFor(world);
        wc.version++;
        if (wc.chunks.remove(chunkKey(chunkX, chunkZ)) != null) {
            chunkEvictions++;
        }
    }

    @Override
    public long version(World world) {
        if (world == null) return 0L;
        return cacheFor(world).version;
    }

    /** Called on ChunkUnloadEvent. */
    public void onChunkUnload(World world, int chunkX, int chunkZ) {
        if (world == null) return;
        WorldCache wc = worlds.get(world.getUID());
        if (wc == null) return;
        if (wc.chunks.remove(chunkKey(chunkX, chunkZ)) != null) {
            chunkEvictions++;
        }
    }

    /** Called on WorldUnloadEvent. */
    public void onWorldUnload(World world) {
        if (world != null) worlds.remove(world.getUID());
    }

    public void clear() {
        worlds.clear();
    }

    /** Evicts chunks that have not been used for a long time (memory hygiene, called periodically). */
    public void evictIdleChunks(long olderThanTick) {
        for (WorldCache wc : worlds.values()) {
            if (wc.chunks.isEmpty()) continue;
            final long[] toRemove = new long[wc.chunks.size()];
            final int[] count = {0};
            wc.chunks.forEach((key, mask) -> {
                if (mask.lastUsedTick < olderThanTick) {
                    toRemove[count[0]++] = key;
                }
            });
            for (int i = 0; i < count[0]; i++) {
                wc.chunks.remove(toRemove[i]);
                chunkEvictions++;
            }
        }
    }

    /** Debug helper: whether the chunk is currently cached. */
    public boolean isChunkCached(World world, int cx, int cz) {
        WorldCache wc = worlds.get(world.getUID());
        return wc != null && wc.chunks.get(chunkKey(cx, cz)) != null;
    }

    public long currentServerTick() {
        try {
            return Bukkit.getCurrentTick();
        } catch (Throwable t) {
            return 0L;
        }
    }
}

