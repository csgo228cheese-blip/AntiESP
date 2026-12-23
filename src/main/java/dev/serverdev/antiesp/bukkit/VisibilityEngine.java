package dev.serverdev.antiesp.bukkit;

import com.github.retrooper.packetevents.protocol.world.waypoint.TrackedWaypoint;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWaypoint;
import dev.serverdev.antiesp.config.AntiEspConfig;
import dev.serverdev.antiesp.core.EntityGate;
import dev.serverdev.antiesp.core.GateMode;
import dev.serverdev.antiesp.core.PlayerVisibilityPolicy;
import dev.serverdev.vision.anticore.entity.EntityInfoService;
import dev.serverdev.vision.core.entity.EntityInfoMode;
import dev.serverdev.vision.core.occlusion.LineOfSightTester;
import dev.serverdev.vision.core.occlusion.OcclusionSource;
import dev.serverdev.antiesp.core.SurfaceBand;
import dev.serverdev.antiesp.core.VisibilityStateMachine;
import dev.serverdev.vision.api.AntiEspApi;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Main-thread visibility engine: decides, per (observer, target), whether the observer's client may
 * know about the entity, and drives packet-level transitions through {@link EntityGate}s shared with
 * the Netty packet listener.
 */
public final class VisibilityEngine implements AntiEspApi {
    private static final int GRID_SHIFT = 5;          // 32x32 block cells
    private static final int GRID_SIZE = 1 << GRID_SHIFT;
    private static final int DIRTY_RADIUS = 24;
    /**
     * Targets with the same hitbox dimensions whose positions are within this
     * distance (blocks) share one line-of-sight test per evaluation pass. This
     * keeps dense piles of identical mobs from spending hundreds of identical
     * silhouette grids; the small geometric tolerance is deliberate.
     */


    private final Plugin plugin;
    private final BukkitOcclusionCache cache;
    private final EntityInfoService info;
    private final java.util.function.BooleanSupplier strictRaycast;
    private volatile AntiEspConfig config;

    private final ConcurrentHashMap<UUID, ObserverSession> sessions = new ConcurrentHashMap<>();
    private final double[] cameraScratch = new double[3];

    private long tick;
    private int evalCursor;
    private long lastHygieneTick;
    private long lastRevalidateTick;

    // dirty blocks (block changes that may open/close a line of sight)
    private final ArrayDeque<long[]> dirtyBlocks = new ArrayDeque<>(); // {worldIndex? no: stored separately}
    private final ArrayDeque<DirtyBlock> dirtyQueue = new ArrayDeque<>();

    // diagnostics
    private long statRays;
    private long statEvaluations;
    private long statTransitions;
    private long statHide;
    private long statShow;
    private long statStrip;
    private long statBudgetSkips;
    private long statPacketsDropped; // updated by the packet listener
    private long statEvalNanos;
    private long statEvalPasses;
    private long statEvalMaxNanos;

    private static final class DirtyBlock {
        final UUID worldId;
        final int x, y, z;

        DirtyBlock(UUID worldId, int x, int y, int z) {
            this.worldId = worldId;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static final class WorldGrid {
        final World world;
        final dev.serverdev.vision.core.util.Long2ObjectMap<ArrayList<Entity>> cells =
                new dev.serverdev.vision.core.util.Long2ObjectMap<>(64);

        WorldGrid(World world) {
            this.world = world;
        }

        void add(Entity e) {
            int cx = Math.floorDiv((int) Math.floor(e.getX()), GRID_SIZE);
            int cz = Math.floorDiv((int) Math.floor(e.getZ()), GRID_SIZE);
            long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
            ArrayList<Entity> list = cells.get(key);
            if (list == null) {
                list = new ArrayList<>(8);
                cells.put(key, list);
            }
            list.add(e);
        }
    }

    public VisibilityEngine(Plugin plugin, BukkitOcclusionCache cache, AntiEspConfig config,
                            EntityInfoService info, java.util.function.BooleanSupplier strictRaycast) {
        this.plugin = plugin;
        this.cache = cache;
        this.config = config;
        this.info = info;
        this.strictRaycast = strictRaycast;
    }

    public AntiEspConfig config() {
        return config;
    }

    public BukkitOcclusionCache cache() {
        return cache;
    }

    public EntityInfoService info() {
        return info;
    }

    public static EntityInfoMode infoMode(EntityGate gate, Entity target) {
        int mode = gate.mode();
        if (mode == GateMode.HIDDEN) {
            return EntityInfoMode.HIDDEN;
        }
        if (mode == GateMode.STRIPPED) {
            return EntityInfoMode.STRIPPED;
        }
        return target instanceof Player ? EntityInfoMode.SPOOF : EntityInfoMode.PASS;
    }

    public long currentTick() {
        return tick;
    }

    // ------------------------------------------------------------------ sessions

    public ObserverSession getSession(UUID uuid) {
        return sessions.get(uuid);
    }

    public void createSession(Player player) {
        sessions.computeIfAbsent(player.getUniqueId(), k -> {
            ObserverSession s = new ObserverSession(k, player);
            s.passthrough = true;
            return s;
        });
    }

    /** PlayerJoinEvent: start filtering. */
    public void onJoin(Player player) {
        ObserverSession s = sessions.computeIfAbsent(player.getUniqueId(), k -> new ObserverSession(k, player));
        s.passthrough = true; // force enablePassthrough to run and then reconcile
        markWorld(s);
        refreshSession(s, config);
        if (!s.passthrough) {
            // reconcileObserver already created gates; evaluate now
            evaluateSessionImmediate(s);
        }
    }

    public void removeSession(UUID uuid) {
        ObserverSession s = sessions.remove(uuid);
        if (s != null) {
            // no packets to send: the connection is closing
            s.clearGates();
            s.passthrough = true;
        }
    }

    public Collection<ObserverSession> sessions() {
        return sessions.values();
    }

    private void markWorld(ObserverSession s) {
        World w = s.player.getWorld();
        s.world = w;
        s.worldId = w.getUID();
        s.worldName = w.getName();
    }

    // ------------------------------------------------------------------ tick

    /** Called every server tick by the plugin scheduler (main thread). */
    public void onTick() {
        tick++;
        AntiEspConfig cfg = this.config;
        if (!cfg.enabled()) {
            if (!sessions.isEmpty()) ensureAllPassthrough();
            return;
        }
        sampleVelocities(cfg);
        drainUnknownSpawns(cfg);
        if (tick % cfg.checkIntervalTicks() == 0) {
            evaluateAll(cfg);
        }
        if (tick - lastHygieneTick >= 200) {
            lastHygieneTick = tick;
            cache.setTickSource(this::currentTick);
            cache.evictIdleChunks(tick - 600);
        }
    }

    private void ensureAllPassthrough() {
        for (ObserverSession s : sessions.values()) {
            if (!s.passthrough) enablePassthrough(s);
        }
    }

    private void sampleVelocities(AntiEspConfig cfg) {
        double max = cfg.predictMaxSpeed();
        for (ObserverSession s : sessions.values()) {
            if (s.passthrough) continue;
            Player p = s.player;
            if (!p.isOnline()) continue;
            double x = p.getX(), y = p.getY(), z = p.getZ();
            if (s.lastSampleTick == tick - 1) {
                double dx = x - s.lastSampleX, dy = y - s.lastSampleY, dz = z - s.lastSampleZ;
                double distSq = dx * dx + dy * dy + dz * dz;
                if (distSq < 64.0) { // ignore teleports
                    s.velX = clampD(dx, -max, max);
                    s.velY = clampD(dy, -max, max);
                    s.velZ = clampD(dz, -max, max);
                } else {
                    s.velX = 0;
                    s.velY = 0;
                    s.velZ = 0;
                }
            } else {
                s.velX = 0;
                s.velY = 0;
                s.velZ = 0;
            }
            s.lastSampleX = x;
            s.lastSampleY = y;
            s.lastSampleZ = z;
            s.lastSampleTick = tick;
        }
    }

    private void drainUnknownSpawns(AntiEspConfig cfg) {
        cache.beginPass(16);
        try {
            for (ObserverSession s : sessions.values()) {
                if (s.unknownSpawns.isEmpty()) continue;
                Integer id;
                while ((id = s.unknownSpawns.poll()) != null) {
                    EntityGate gate = s.gates.get(id);
                    if (gate == null) continue;
                    Entity e;
                    if (gate.entity instanceof Entity bound) {
                        // The gate was bound before its spawn packet arrived and
                        // the packet was cancelled. Re-evaluate the bound target
                        // instead of dropping the queue entry; otherwise a mob
                        // that was momentarily occluded at spawn can stay
                        // invisible forever.
                        e = bound;
                    } else {
                        e = SpigotConversionUtil.getEntityById(s.player.getWorld(), id);
                        if (e == null) continue;
                        bindGate(s, gate, e);
                    }
                    if (!e.isValid()) continue;
                    gate.hasLastEval = false;
                    refreshSession(s, cfg);
                    if (s.passthrough) continue;
                    LosClusterCache losClusters = clustersFor(s, cfg);
                    int[] budget = {cfg.maxRaysPerTick()};
                    evaluateGate(s, gate, e, cfg, budget, false, losClusters);
                    if (budget[0] <= 0) break;
                }
            }
        } finally {
            cache.endPass();
        }
    }

    // ------------------------------------------------------------------ public event hooks (main thread)

    /** Called when a player joins, respawns, changes world or changes game mode (as observer). */
    public void onObserverContextChanged(Player player) {
        ObserverSession s = sessions.get(player.getUniqueId());
        if (s == null) return;
        AntiEspConfig cfg = this.config;
        World old = s.world;
        World now = player.getWorld();
        if (old != null && (!old.getUID().equals(now.getUID()))) {
            // world changed: drop gates (server will re-send spawns for the new world)
            s.clearGates();
            s.passthrough = true; // re-reconcile and re-evaluate
            s.hasEvalSnapshot = false;
        }
        s.dirtyAll = true;
        s.lastSampleTick = Long.MIN_VALUE;
        refreshSession(s, cfg);
        if (!s.passthrough) evaluateSessionImmediate(s);
    }

    /** Called when an entity is added to a world (spawn, chunk load, join). */
    public void onEntityAdded(Entity entity) {
        AntiEspConfig cfg = this.config;
        if (!cfg.enabled()) return;
        if (!cfg.isTypeManaged(entity.getType())) return;
        World world = entity.getWorld();
        if (cfg.isWorldDisabled(world.getName())) return;
        double r = maxScanRadius(cfg, world.getName());
        double rSq = r * r;
        int[] budget = {Math.max(128, cfg.maxRaysPerTick() / 4)};
        cache.beginPass(1);
        try {
            for (ObserverSession s : sessions.values()) {
                if (s.passthrough) continue;
                if (s.world == null || !s.worldId.equals(world.getUID())) continue;
                if (s.player == entity) continue;
                double dx = entity.getX() - s.x, dy = entity.getY() - s.eyeY, dz = entity.getZ() - s.z;
                if (dx * dx + dy * dy + dz * dz > rSq) continue;
                if (s.gates.containsKey(entity.getEntityId())) continue;
                EntityGate gate = createGate(s, entity, false, false);
                refreshSession(s, cfg);
                if (s.passthrough) return;
                evaluateGate(s, gate, entity, cfg, budget, false, clustersFor(s, cfg));
                if (budget[0] <= 0) break;
            }
        } finally {
            cache.endPass();
        }
    }

    /** Called when an entity is removed from a world (despawn, chunk unload, death removal). */
    public void onEntityRemoved(Entity entity) {
        int id = entity.getEntityId();
        UUID uuid = entity.getUniqueId();
        for (ObserverSession s : sessions.values()) {
            EntityGate gate = s.gates.get(id);
            if (gate != null && uuid.equals(gate.entityUuid)) {
                s.gates.remove(id, gate);
                if (entity instanceof Player) s.playerGates.remove(uuid, gate);
            }
        }
    }

    /** Called when a target's visible traits change (glowing/invisibility/named). */
    public void markTargetDirty(Entity entity) {
        int id = entity.getEntityId();
        for (ObserverSession s : sessions.values()) {
            EntityGate gate = s.gates.get(id);
            if (gate != null) gate.hasLastEval = false;
        }
    }

    public void markObserverDirty(Player player) {
        ObserverSession s = sessions.get(player.getUniqueId());
        if (s != null) s.dirtyAll = true;
    }

    /** Called when a block changes. Invalidates cache and schedules affected gates for re-evaluation. */
    public void onBlockChanged(World world, int x, int y, int z) {
        cache.invalidateBlock(world, x, y, z);
        if (dirtyQueue.size() >= 512) {
            // too many changes: mark all observers of this world dirty
            AntiEspConfig cfg = this.config;
            for (ObserverSession s : sessions.values()) {
                if (s.world != null && world.getUID().equals(s.worldId)) s.dirtyAll = true;
            }
            dirtyQueue.clear();
            return;
        }
        dirtyQueue.add(new DirtyBlock(world.getUID(), x, y, z));
    }

    /** Bulk edit (command /fill, /clone, WorldEdit hooks). Invalidates chunks and nearby gates. */
    public void onRegionChanged(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int minCx = minX >> 4, maxCx = maxX >> 4, minCz = minZ >> 4, maxCz = maxZ >> 4;
        long chunks = (long) (maxCx - minCx + 1) * (maxCz - minCz + 1);
        if (chunks > 4096) {
            cache.invalidateWorld(world);
        } else {
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    cache.invalidateChunk(world, cx, cz);
                }
            }
        }
        if (dirtyQueue.size() >= 512) dirtyQueue.clear();
        dirtyQueue.add(new DirtyBlock(world.getUID(), (minX + maxX) >> 1, (minY + maxY) >> 1, (minZ + maxZ) >> 1));
        AntiEspConfig cfg = this.config;
        for (ObserverSession s : sessions.values()) {
            if (s.passthrough || s.world == null || !s.worldId.equals(world.getUID())) continue;
            // conservative: mark all gates whose target is within 64 blocks of the region
            for (EntityGate g : s.gates.values()) {
                if (!(g.entity instanceof Entity e)) continue;
                double ex = e.getX(), ez = e.getZ();
                if (ex >= minX - 64 && ex <= maxX + 64 && ez >= minZ - 64 && ez <= maxZ + 64) {
                    g.hasLastEval = false;
                }
            }
        }
    }

    /** Marks gates near a single changed block dirty (runs at the start of evaluateAll). */
    private void processDirtyBlocks() {
        if (dirtyQueue.size() > 16) {
            // A fill/explosion produced many edits in one tick. Group them by
            // world and mark gates once against the bounding box instead of
            // paying dirtyBlocks x gates entity lookups.
            java.util.Map<UUID, int[]> boxes = new HashMap<>();
            DirtyBlock d;
            while ((d = dirtyQueue.poll()) != null) {
                int[] box = boxes.get(d.worldId);
                if (box == null) {
                    boxes.put(d.worldId, new int[]{d.x, d.y, d.z, d.x, d.y, d.z});
                } else {
                    if (d.x < box[0]) box[0] = d.x;
                    if (d.y < box[1]) box[1] = d.y;
                    if (d.z < box[2]) box[2] = d.z;
                    if (d.x > box[3]) box[3] = d.x;
                    if (d.y > box[4]) box[4] = d.y;
                    if (d.z > box[5]) box[5] = d.z;
                }
            }
            int radius = DIRTY_RADIUS + 16;
            for (ObserverSession s : sessions.values()) {
                if (s.passthrough || s.world == null) continue;
                int[] box = boxes.get(s.worldId);
                if (box == null) continue;
                if (s.x < box[0] - radius || s.x > box[3] + radius
                        || s.z < box[2] - radius || s.z > box[5] + radius
                        || s.eyeY < box[1] - radius || s.eyeY > box[4] + radius) {
                    continue;
                }
                for (EntityGate g : s.gates.values()) {
                    if (!(g.entity instanceof Entity e)) continue;
                    if (e.getX() >= box[0] - radius && e.getX() <= box[3] + radius
                            && e.getY() >= box[1] - radius && e.getY() <= box[4] + radius
                            && e.getZ() >= box[2] - radius && e.getZ() <= box[5] + radius) {
                        g.hasLastEval = false;
                    }
                }
            }
            return;
        }
        while (!dirtyQueue.isEmpty()) {
            DirtyBlock d = dirtyQueue.poll();
            for (ObserverSession s : sessions.values()) {
                if (s.passthrough || s.world == null || !s.worldId.equals(d.worldId)) continue;
                if (Math.abs(s.x - d.x) > 80 || Math.abs(s.z - d.z) > 80) continue;
                for (EntityGate g : s.gates.values()) {
                    if (!(g.entity instanceof Entity e)) continue;
                    if (Math.abs(e.getX() - d.x) <= DIRTY_RADIUS + 16 && Math.abs(e.getZ() - d.z) <= DIRTY_RADIUS + 16) {
                        g.hasLastEval = false;
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ evaluation

    private double maxScanRadius(AntiEspConfig cfg, String worldName) {
        double base = cfg.maxDistance(worldName);
        if (cfg.playerNametagGate(worldName)) {
            base = Math.max(base, cfg.playerNametagRadius());
        }
        return base + (cfg.f5Enabled() ? cfg.f5Distance() : 0.0) + 2.5;
    }

    private void refreshSession(ObserverSession s, AntiEspConfig cfg) {
        Player p = s.player;
        World w = p.getWorld();
        if (s.world == null || !w.getUID().equals(s.worldId)) {
            if (s.world != null) {
                // world changed under us (should normally be signalled by events)
                s.clearGates();
                s.passthrough = true;
                s.hasEvalSnapshot = false;
            }
            markWorld(s);
        }
        s.x = p.getX();
        s.y = p.getY();
        s.z = p.getZ();
        s.eyeY = (p.getY() + p.getEyeHeight());
        s.yaw = p.getYaw();
        s.pitch = p.getPitch();

        boolean bypass = !cfg.enabled()
                || cfg.targetsOff()
                || cfg.isWorldDisabled(s.worldName)
                || p.hasPermission(cfg.bypassPermission())
                || (cfg.observerSpectator() == AntiEspConfig.ObserverSpectatorPolicy.BYPASS
                && p.getGameMode() == GameMode.SPECTATOR);
        if (bypass) {
            if (!s.passthrough) enablePassthrough(s);
            return;
        }
        if (s.passthrough) {
            s.passthrough = false;
            reconcileObserver(s, cfg);
        }
        // per-session environment
        s.blindness = cfg.blindnessEnabled() && p.hasPotionEffect(PotionEffectType.BLINDNESS);
        if (cfg.lavaFogEnabled()) {
            int bx = (int) Math.floor(s.x), by = (int) Math.floor(s.eyeY), bz = (int) Math.floor(s.z);
            Block b = s.world.getBlockAt(bx, by, bz);
            s.eyeInLava = b.getType() == Material.LAVA;
        } else {
            s.eyeInLava = false;
        }
    }

    private void enablePassthrough(ObserverSession s) {
        for (EntityGate gate : s.gates.values()) {
            if (gate.mode() != GateMode.VISIBLE) {
                int trans = gate.beginTransition(GateMode.VISIBLE);
                if (trans == EntityGate.TRANSITION_SEND_SPAWN_BUNDLE && gate.entity instanceof Entity e && e.isValid()) {
                    try {
                        EntityResync.sendSpawnBundle(s.player, e, gate,
                                visiblePassengers(s, e), null, null, info);
                    } catch (Throwable t) {
                        gate.failSpawnBundle();
                        plugin.getLogger().log(Level.WARNING, "AntiESP: failed to resend entity on bypass", t);
                    }
                }
            }
        }
        s.clearGates();
        s.passthrough = true;
        s.hasEvalSnapshot = false;
        s.dirtyAll = true;
    }

    private void reconcileObserver(ObserverSession s, AntiEspConfig cfg) {
        s.clearGates();
        World w = s.world;
        double r = maxScanRadius(cfg, s.worldName);
        double rSq = r * r;
        for (Entity e : w.getEntities()) {
            if (e == s.player) continue;
            if (!cfg.isTypeManaged(e.getType())) continue;
            double dx = e.getX() - s.x, dy = e.getY() - s.eyeY, dz = e.getZ() - s.z;
            if (dx * dx + dy * dy + dz * dz > rSq) continue;
            // Ask Paper whether the server actually tracks this entity for the observer. The client
            // previously received every packet (passthrough was active), so a server-tracked entity
            // is also client-known. Guessing "not tracked" here used to leave a player permanently
            // invisible after OFF -> ALL / bypass -> filtering: HIDDEN -> VISIBLE cannot send a
            // synthetic spawn when serverTracked is false, and the server never re-sends a spawn for
            // an entity it already tracks.
            boolean serverTracks = isTrackedBy(e, s.player);
            createGate(s, e, serverTracks, serverTracks);
        }
        s.dirtyAll = true;
        s.hasEvalSnapshot = false;
    }

    private EntityGate createGate(ObserverSession s, Entity e, boolean assumeClient, boolean assumeServer) {
        // A gate for an entity the client already knows must start in VISIBLE so that a subsequent
        // hidden decision triggers a real destroy packet (the state machine never emits a transition
        // when the initial level already equals the desired level).
        int initialMode = assumeClient ? GateMode.VISIBLE : GateMode.HIDDEN;
        EntityGate gate = new EntityGate(e.getEntityId(), e.getUniqueId(), initialMode);
        gate.entity = e;
        gate.setPlayerTarget(e instanceof Player);
        gate.entityTypeOrdinal = e.getType().ordinal();
        gate.hasLastEval = false;
        if (assumeClient || assumeServer) gate.assumeExisting(assumeServer, assumeClient);
        s.gates.put(gate.entityId, gate);
        if (e instanceof Player) s.playerGates.put(gate.entityUuid, gate);
        return gate;
    }

    private void removeGate(ObserverSession s, EntityGate gate) {
        if (s.gates.remove(gate.entityId, gate)) {
            if (gate.entity instanceof Player) s.playerGates.remove(gate.entityUuid, gate);
        }
    }

    private void bindGate(ObserverSession s, EntityGate gate, Entity e) {
        gate.entity = e;
        gate.setPlayerTarget(e instanceof Player);
        if (e instanceof Player) s.playerGates.putIfAbsent(gate.entityUuid, gate);
    }

    private void evaluateSessionImmediate(ObserverSession s) {
        AntiEspConfig cfg = this.config;
        WorldGrid grid = buildGrid(s.player.getWorld());
        int[] budget = {cfg.maxRaysPerTick()};
        for (EntityGate g : s.gates.values()) g.hasLastEval = false;
        s.dirtyAll = false;
        cache.beginPass(2);
        try {
            evaluateObserver(s, grid, cfg, budget, tick);
        } finally {
            cache.endPass();
        }
        publishHiddenBoxes(s);
    }

    private void evaluateAll(AntiEspConfig cfg) {
        long startNs = System.nanoTime();
        if (!dirtyQueue.isEmpty()) processDirtyBlocks();
        long afterDirtyNs = System.nanoTime();

        Object[] arr = sessions.values().toArray();
        if (arr.length == 0) return;
        Map<UUID, WorldGrid> grids = new HashMap<>();
        long now = tick;

        // Block edits that bypass Bukkit events (console/RCON, command blocks, WorldEdit/FAWE)
        // invalidate nothing. Re-evaluate every gate once per cache TTL so the underlying section
        // rebuild picks such edits up; without a movement or event trigger a stationary pair would
        // otherwise keep a stale occlusion decision forever.
        long ttl = cfg.sectionTtlTicks();
        if (ttl > 0 && now - lastRevalidateTick >= ttl) {
            lastRevalidateTick = now;
            for (Object o : arr) {
                ObserverSession s = (ObserverSession) o;
                if (s.passthrough) continue;
                for (EntityGate g : s.gates.values()) g.hasLastEval = false;
            }
        }

        // rotate start position for fairness when the ray budget is exhausted
        int start = (int) (evalCursor++ % arr.length);
        int[] budget = {cfg.maxRaysPerTick()};
        long gridNanos = 0;
        long evalNanos = 0;
        cache.beginPass(2);
        try {
            for (int i = 0; i < arr.length; i++) {
                ObserverSession s = (ObserverSession) arr[(start + i) % arr.length];
                if (s.passthrough && !isPotentiallyManaged(s, cfg)) continue;
                refreshSession(s, cfg);
                if (s.passthrough) continue;
                World world = s.world;
                WorldGrid grid = grids.get(s.worldId);
                if (grid == null) {
                    long t = System.nanoTime();
                    grid = buildGrid(world);
                    gridNanos += System.nanoTime() - t;
                    grids.put(s.worldId, grid);
                }
                if (s.dirtyAll) {
                    for (EntityGate g : s.gates.values()) g.hasLastEval = false;
                    s.dirtyAll = false;
                }
                long t = System.nanoTime();
                evaluateObserver(s, grid, cfg, budget, now);
                evalNanos += System.nanoTime() - t;
                publishHiddenBoxes(s);
                if (budget[0] <= 0) {
                    s.blockedByBudget++;
                }
            }
        } finally {
            cache.endPass();
        }
        long elapsed = System.nanoTime() - startNs;
        statEvalNanos += elapsed;
        statEvalPasses++;
        if (elapsed > statEvalMaxNanos) statEvalMaxNanos = elapsed;
        if (elapsed > 30_000_000L && cfg.debugLog()) {
            plugin.getLogger().info("[debug] slow eval: total=" + (elapsed / 1_000_000) + "ms dirty="
                    + ((afterDirtyNs - startNs) / 1_000_000) + "ms grid=" + (gridNanos / 1_000_000)
                    + "ms eval=" + (evalNanos / 1_000_000) + "ms sessions=" + arr.length
                    + " grids=" + grids.size() + " gates=" + sessions.values().stream()
                    .mapToInt(s -> s.gates.size()).sum());
        }
    }

    private boolean isPotentiallyManaged(ObserverSession s, AntiEspConfig cfg) {
        if (!cfg.enabled() || cfg.targetsOff()) return false;
        if (!s.player.isOnline()) return false;
        if (cfg.isWorldDisabled(s.player.getWorld().getName())) return false;
        if (s.player.hasPermission(cfg.bypassPermission())) return false;
        if (cfg.observerSpectator() == AntiEspConfig.ObserverSpectatorPolicy.BYPASS
                && s.player.getGameMode() == GameMode.SPECTATOR) return false;
        return true;
    }

    private WorldGrid buildGrid(World world) {
        WorldGrid grid = new WorldGrid(world);
        for (Entity e : world.getEntities()) {
            grid.add(e);
        }
        return grid;
    }

    private LosClusterCache clustersFor(ObserverSession s, AntiEspConfig cfg) {
        World world = s.world;
        long stamp = 0L;
        if (world != null) {
            stamp = cache.version(world) + 31L * cache.ttlRebuilds() + 131L * cache.chunkEvictions();
        }
        long ttl = cfg.sectionTtlTicks();
        if (ttl > 0L) {
            // Cached visibility must expire on the same safety-refresh interval
            // as the section cache, otherwise a stale cluster result prevents
            // the sections (and TTL rebuilds) from ever being refreshed.
            stamp = stamp * 31L + tick / ttl;
        }
        s.losClusterCache.prepare(cfg, s.worldId, stamp, strictRaycast.getAsBoolean(),
                s.x, s.eyeY, s.z, s.yaw, s.pitch, s.velX, s.velY, s.velZ, cfg.f5Enabled());
        return s.losClusterCache;
    }

    private void evaluateObserver(ObserverSession s, WorldGrid grid, AntiEspConfig cfg, int[] budget, long now) {
        s.raysSpent = 0;
        LosClusterCache losClusters = clustersFor(s, cfg);
        double r = maxScanRadius(cfg, s.worldName);
        double rSq = r * r;
        int minCx = Math.floorDiv((int) Math.floor(s.x - r), GRID_SIZE);
        int maxCx = Math.floorDiv((int) Math.floor(s.x + r), GRID_SIZE);
        int minCz = Math.floorDiv((int) Math.floor(s.z - r), GRID_SIZE);
        int maxCz = Math.floorDiv((int) Math.floor(s.z + r), GRID_SIZE);
        boolean aborted = false;
        for (int cx = minCx; cx <= maxCx && !aborted; cx++) {
            for (int cz = minCz; cz <= maxCz && !aborted; cz++) {
                long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
                ArrayList<Entity> cell = grid.cells.get(key);
                if (cell == null) continue;
                for (int i = 0; i < cell.size(); i++) {
                    if (budget[0] <= 0) {
                        aborted = true;
                        break;
                    }
                    Entity e = cell.get(i);
                    if (e == s.player) continue;
                    double dx = e.getX() - s.x, dy = e.getY() - s.eyeY, dz = e.getZ() - s.z;
                    if (dx * dx + dy * dy + dz * dz > rSq) continue;
                    evaluateEntity(s, e, cfg, budget, now, losClusters);
                }
            }
        }
        // periodic sweep: drop gates whose entity vanished or left the scan radius
        long sweepInterval = Math.max(10L, cfg.checkIntervalTicks() * 10L);
        if (s.lastSweepTick == Long.MIN_VALUE || tick - s.lastSweepTick >= sweepInterval) {
            s.lastSweepTick = tick;
            sweepGates(s, r + 8.0, cfg);
        }
    }

    private void sweepGates(ObserverSession s, double radius, AntiEspConfig cfg) {
        double rSq = radius * radius;
        List<EntityGate> remove = null;
        for (EntityGate g : s.gates.values()) {
            Entity e = g.entity instanceof Entity ? (Entity) g.entity : null;
            boolean drop = false;
            if (e == null || !e.isValid() || e.isDead()) {
                // dead entities may still be tracked for the death animation; only isValid()==false means removed
                drop = e == null || !e.isValid();
            } else if (e.getWorld() != s.world) {
                drop = true;
            } else if (!cfg.isTypeManaged(e.getType())) {
                drop = true;
            } else {
                double dx = e.getX() - s.x, dy = e.getY() - s.eyeY, dz = e.getZ() - s.z;
                if (dx * dx + dy * dy + dz * dz > rSq) drop = true;
            }
            if (drop) {
                if (remove == null) remove = new ArrayList<>(4);
                remove.add(g);
            }
        }
        if (remove != null) {
            for (EntityGate g : remove) {
                if (g.clientTracked()) {
                    // The gate is leaving our scan radius while the client still knows the entity.
                    // Drop the client copy before forgetting the gate; otherwise a later lazy
                    // re-creation cannot distinguish a known entity from an intercepted spawn and
                    // either leaks a visible mob or leaves it permanently invisible.
                    EntityResync.sendDestroy(s.player, g.entityId, info);
                }
                removeGate(s, g);
            }
        }
    }

    private void evaluateEntity(ObserverSession s, Entity entity, AntiEspConfig cfg, int[] budget, long now,
                                LosClusterCache losClusters) {
        if (!cfg.isTypeManaged(entity.getType())) {
            EntityGate gate = s.gates.get(entity.getEntityId());
            if (gate != null && gate.entity == entity) {
                int trans = gate.beginTransition(GateMode.VISIBLE);
                if (trans == EntityGate.TRANSITION_SEND_SPAWN_BUNDLE) {
                    try {
                        EntityResync.sendSpawnBundle(s.player, entity, gate, visiblePassengers(s, entity), null, null, info);
                    } catch (Throwable t) {
                        gate.failSpawnBundle();
                    }
                }
                removeGate(s, gate);
            }
            return;
        }
        EntityGate gate = s.gates.get(entity.getEntityId());
        if (gate != null && gate.entity == null && entity.getUniqueId().equals(gate.entityUuid)) {
            // Packet-fallback gate for this exact entity: its natural spawn was
            // intercepted, so clientTracked is authoritative (false). Bind it
            // instead of replacing it with an assumed-existing VISIBLE gate.
            bindGate(s, gate, entity);
        } else if (gate != null && (gate.entity != entity || !entity.getUniqueId().equals(gate.entityUuid))) {
            // entity id was reused for another entity: drop the stale gate
            removeGate(s, gate);
            gate = null;
        }
        if (gate == null) {
            boolean serverTracks = isTrackedBy(entity, s.player);
            // Never assume the client already received this spawn. If it did,
            // a synthetic spawn bundle is harmless; if its spawn was cancelled,
            // this is the only packet that can make the entity visible again.
            gate = createGate(s, entity, false, serverTracks);
        }
        evaluateGate(s, gate, entity, cfg, budget, true, losClusters);
    }

    /**
     * Core per-pair evaluation. When {@code allowAbortOnBudget} is true and the budget is exhausted before
     * any ray was cast, the gate is skipped (keeps its previous state, hasLastEval stays false).
     *
     * @param losClusters optional per-observer cache that shares one LOS result among targets with
     *                    the same hitbox dimensions within 0.5 blocks; null disables clustering
     */
    private void evaluateGate(ObserverSession s, EntityGate gate, Entity e, AntiEspConfig cfg, int[] budget,
                              boolean allowAbortOnBudget, LosClusterCache losClusters) {
        long now = tick;
        double tx = e.getX(), ty = e.getY(), tz = e.getZ();
        double w = e.getWidth(), h = e.getHeight();
        double minX = tx - w * 0.5, maxX = tx + w * 0.5;
        double minY = ty, maxY = ty + h;
        double minZ = tz - w * 0.5, maxZ = tz + w * 0.5;
        double ex = s.x, ey = s.eyeY, ez = s.z;

        boolean changed = !gate.hasLastEval
                || gate.machine.blockedStreak() > 0 || gate.machine.visibleStreak() > 0
                || Math.abs(ex - gate.lastObsX) > 0.02 || Math.abs(ey - gate.lastObsY) > 0.02 || Math.abs(ez - gate.lastObsZ) > 0.02
                || (cfg.f5Enabled() && (Math.abs(s.yaw - gate.lastObsYaw) > 0.25 || Math.abs(s.pitch - gate.lastObsPitch) > 0.25))
                || Math.abs(tx - gate.lastTgtX) > 0.02 || Math.abs(ty - gate.lastTgtY) > 0.02 || Math.abs(tz - gate.lastTgtZ) > 0.02
                || Math.abs(w - gate.lastTgtW) > 0.01 || Math.abs(h - gate.lastTgtH) > 0.01;
        if (!changed && gate.lastEvalTick == now) {
            return;
        }
        if (!changed) {
            // nothing moved and blocks unchanged -> visibility cannot have changed
            gate.lastEvalTick = now;
            return;
        }
        if (allowAbortOnBudget && budget[0] <= 0) {
            gate.hasLastEval = false;
            statBudgetSkips++;
            return;
        }

        updateGateVelocity(gate, e, now);
        OcclusionSource source = cache.source(s.world);
        double maxR = Math.max(cfg.maxDistance(s.worldName), cfg.playerNametagGate(s.worldName) ? cfg.playerNametagRadius() : 0.0)
                + (cfg.f5Enabled() ? cfg.f5Distance() : 0.0);
        double qx = clampD(ex, minX, maxX), qy = clampD(ey, minY, maxY), qz = clampD(ez, minZ, maxZ);
        double distSq = sq(ex - qx) + sq(ey - qy) + sq(ez - qz);
        boolean tooFar = distSq > maxR * maxR;
        boolean fog = cfg.blindnessEnabled() && s.blindness && distSq > cfg.blindnessDistance() * cfg.blindnessDistance();
        boolean lava = cfg.lavaFogEnabled() && s.eyeInLava && distSq > cfg.lavaFogDistance() * cfg.lavaFogDistance();

        boolean playerTarget = e instanceof Player;
        boolean glowing = isGlowing(e);
        // Glowing entities are exempt from AntiESP hiding for as long as the effect lasts:
        // the glow outline is visible through walls for every player anyway.
        boolean glowingVisible = glowing && cfg.glowingThroughWalls();
        boolean forceVisible = glowingVisible;
        boolean forceHidden = false;
        if (!glowingVisible && e instanceof LivingEntity le && le.isLeashed()) {
            try {
                if (le.getLeashHolder() == s.player) forceVisible = true;
            } catch (IllegalStateException raceWithUnleash) {
                // the leash was removed between isLeashed() and getLeashHolder(); nothing to exempt
            }
        }
        if (!glowingVisible && s.player.getVehicle() == e) forceVisible = true;
        boolean invisible = isInvisible(e);
        if (!glowingVisible && cfg.invisiblePolicy() == AntiEspConfig.InvisiblePolicy.HIDE_ALWAYS && invisible) {
            forceHidden = true;
        }
        if (!glowingVisible && forceHidden == false && cfg.hidePassengersOfHidden()) {
            Entity vehicle = e.getVehicle();
            if (vehicle != null && vehicle != s.player) {
                EntityGate vg = s.gates.get(vehicle.getEntityId());
                if (vg != null && vg.mode() == GateMode.HIDDEN) forceHidden = true;
            }
        }
        if (!glowingVisible && !forceVisible && e instanceof Player tp && tp.getGameMode() == GameMode.SPECTATOR
                && cfg.targetSpectator() == AntiEspConfig.TargetSpectatorPolicy.SHOW) {
            forceVisible = true;
        }

        // Player information blackout: no packet about a player is sent beyond the nametag
        // radius. The radius does not shrink while sneaking. Through-wall visibility below is
        // allowed only while the target's nametag is visible; sneaking/invisible targets need
        // clear line of sight instead.
        boolean withinPlayerRadius = true;
        boolean playerOutOfRange = false;
        if (playerTarget && !glowingVisible) {
            if (cfg.playerNametagGate(s.worldName)) {
                withinPlayerRadius = PlayerVisibilityPolicy.withinNametagRadius(
                        distSq, cfg.playerNametagRadius());
                playerOutOfRange = !withinPlayerRadius;
            }
        }
        boolean nametagVisible = playerTarget && wouldShowNametag(e);

        boolean visible;
        boolean predictedVisible = false;
        int raysUsed = 0;
        if (glowingVisible) {
            visible = true;
        } else if (forceHidden || tooFar || fog || lava || playerOutOfRange) {
            visible = false;
        } else if (forceVisible || distSq < cfg.minDistance() * cfg.minDistance()) {
            visible = true;
        } else if (!playerTarget && cfg.surfaceKeepVisible() && inSurfaceBand(s, e, ty, cfg)) {
            // Players are handled by the nametag gate + through-walls policy below, so the
            // surface shortcut must not make an occluded player fully armoured through a wall.
            visible = true;
        } else if (playerTarget && nametagVisible
                && cfg.playerThroughWalls(s.worldName) == AntiEspConfig.PlayerThroughWalls.FULL
                && withinPlayerRadius) {
            visible = true;
        } else {
            LosClusterCache.Decision cached = losClusters == null ? null : losClusters.find(w, h, tx, ty, tz);
            if (cached != null) {
                visible = cached.visible;
                predictedVisible = cached.predictedVisible;
                // Rays were paid by the cluster leader; followers cost no budget.
            } else {
                int nowRays = testLineOfSight(s, source, minX, minY, minZ, maxX, maxY, maxZ, cfg);
                if (cache.consumeBudgetExceeded()) {
                    // A section limit hit mid-ray: discard this decision and retry
                    // on the next pass instead of leaking through an empty mask.
                    gate.hasLastEval = false;
                    budget[0] = 0;
                    return;
                }
                raysUsed += Math.abs(nowRays);
                visible = nowRays > 0;
                if (!visible && cfg.predictEnabled() && cfg.predictLeadTicks() > 0.0) {
                    int predictedRays = testPredicted(s, gate, source, minX, minY, minZ, maxX, maxY, maxZ, cfg, now);
                    if (cache.consumeBudgetExceeded()) {
                        gate.hasLastEval = false;
                        budget[0] = 0;
                        return;
                    }
                    predictedVisible = predictedRays > 0;
                    raysUsed += Math.abs(predictedRays);
                }
                if (losClusters != null) {
                    losClusters.add(w, h, tx, ty, tz, visible, predictedVisible);
                }
            }
        }
        budget[0] -= raysUsed;
        s.raysSpent += raysUsed;
        statRays += raysUsed;
        statEvaluations++;

        // Desired level
        int desired;
        if (glowingVisible || (!forceHidden && !playerOutOfRange && (visible || predictedVisible))) {
            desired = VisibilityStateMachine.LEVEL_VISIBLE;
        } else if (!glowingVisible && !forceHidden && !tooFar && !fog && !lava && !playerOutOfRange
                && playerTarget && nametagVisible && withinPlayerRadius
                && PlayerVisibilityPolicy.strippedThroughWalls(false, cfg.playerNametagGate(s.worldName), withinPlayerRadius,
                nametagVisible, cfg.playerThroughWalls(s.worldName))) {
            // Player C inside the nametag radius, nameplate visible, but behind blocks: the
            // body is sent, armour and potion effects are not ("naked through walls").
            desired = VisibilityStateMachine.LEVEL_STRIPPED;
        } else {
            boolean nametag = cfg.nametagPolicy() == AntiEspConfig.NametagPolicy.NAMETAG
                    && !forceHidden && !tooFar && !fog && !lava && !invisible && !playerOutOfRange
                    && wouldShowNametag(e);
            desired = nametag ? VisibilityStateMachine.LEVEL_STRIPPED : VisibilityStateMachine.LEVEL_HIDDEN;
        }

        // update change-tracking fields before any early return
        gate.hasLastEval = true;
        gate.lastEvalTick = now;
        gate.lastObsX = ex;
        gate.lastObsY = ey;
        gate.lastObsZ = ez;
        gate.lastObsYaw = s.yaw;
        gate.lastObsPitch = s.pitch;
        gate.lastTgtX = tx;
        gate.lastTgtY = ty;
        gate.lastTgtZ = tz;
        gate.lastTgtW = w;
        gate.lastTgtH = h;

        int oldLevel = gate.machine.level();
        int newLevel = gate.machine.update(desired, cfg.hideAfterChecks(), cfg.showAfterChecks());
        if (newLevel != oldLevel && newLevel < oldLevel) {
            if (!allowReveal(s, cfg)) {
                gate.machine.reset(oldLevel);
                // Keep the gate eligible for the next pass: without a retry a
                // rate-limited reveal stayed hidden until something moved. The
                // LOS result is already in the pass cluster cache, so the
                // retry is cheap even for hundreds of identical targets.
                gate.hasLastEval = false;
                newLevel = oldLevel;
            }
        }
        if (newLevel == oldLevel) return;

        int newMode = VisibilityStateMachine.toGateMode(newLevel);
        int transition;
        try {
            transition = gate.beginTransition(newMode);
        } catch (Throwable t) {
            gate.machine.reset(oldLevel);
            plugin.getLogger().log(Level.WARNING, "AntiESP: transition failed", t);
            return;
        }
        try {
            if (transition == EntityGate.TRANSITION_SEND_DESTROY) {
                EntityResync.sendDestroy(s.player, gate.entityId, info);
                if (cfg.hideWaypoints() && e instanceof Player && gate.waypoint() instanceof TrackedWaypoint tw) {
                    EntityResync.sendWaypoint(s.player, WrapperPlayServerWaypoint.Operation.UNTRACK, tw, info);
                }
                statHide++;
                statTransitions++;
            } else if (transition == EntityGate.TRANSITION_SEND_SPAWN_BUNDLE) {
                Entity vehicle = e.getVehicle();
                int[] vehiclePassengers = null;
                if (vehicle != null && vehicle != s.player) {
                    EntityGate vg = s.gates.get(vehicle.getEntityId());
                    if (vg == null || vg.mode() != GateMode.HIDDEN) {
                        vehiclePassengers = visiblePassengers(s, vehicle);
                    } else {
                        vehicle = null;
                    }
                }
                EntityResync.sendSpawnBundle(s.player, e, gate, visiblePassengers(s, e), vehicle, vehiclePassengers, info);
                statShow++;
                statTransitions++;
            } else {
                // same client presence: VISIBLE <-> STRIPPED
                EntityInfoMode mode = infoMode(gate, e);
                EntityResync.sendMetadata(s.player, e, gate.entityId, mode, info);
                if (e instanceof LivingEntity living) {
                    if (newLevel == VisibilityStateMachine.LEVEL_STRIPPED) {
                        info.sendEmptyEquipment(s.player, gate.entityId);
                        info.sendRemoveEffects(s.player, living, gate.entityId);
                        statStrip++;
                        statTransitions++;
                    } else {
                        EntityResync.sendEquipment(s.player, living, gate.entityId, mode, info);
                        EntityResync.sendEffects(s.player, living, gate.entityId, mode, info);
                        statTransitions++;
                    }
                }
            }
            gate.lastTransitionTick = now;
            if (cfg.debugLog()) {
                plugin.getLogger().info("[debug] obs=" + s.player.getName() + " target=" + e.getType() + "#" + gate.entityId
                        + " level " + oldLevel + "->" + newLevel + " trans=" + transition
                        + " server=" + gate.serverTracked() + " client=" + gate.clientTracked()
                        + " at " + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", e.getX(), e.getY(), e.getZ())
                        + " desired=" + desired + " rays=" + raysUsed);
            }
        } catch (Throwable t) {
            if (transition == EntityGate.TRANSITION_SEND_SPAWN_BUNDLE) gate.failSpawnBundle();
            gate.machine.reset(oldLevel);
            gate.beginTransition(VisibilityStateMachine.toGateMode(oldLevel));
            plugin.getLogger().log(Level.WARNING, "AntiESP: failed to apply visibility transition for entity " + gate.entityId, t);
        }
    }

    private boolean inSurfaceBand(ObserverSession s, Entity e, double feetY, AntiEspConfig cfg) {
        int blockX = (int) Math.floor(e.getX());
        int blockZ = (int) Math.floor(e.getZ());
        return SurfaceBand.contains(cache.surfaceY(s.world, blockX, blockZ), feetY, cfg.surfaceLayers());
    }

    private boolean allowReveal(ObserverSession s, AntiEspConfig cfg) {
        long now = System.nanoTime();
        if (now - s.revealWindowStartNanos >= 1_000_000_000L) {
            s.revealWindowStartNanos = now;
            s.revealsInWindow = 0;
        }
        if (s.revealsInWindow >= cfg.revealRateLimitPerSecond()) return false;
        s.revealsInWindow++;
        return true;
    }

    /**
     * Returns positive ray count if the target box is visible from the observer's eye or third-person
     * camera, negative ray count if occluded from all relevant viewpoints.
     */
    private int testLineOfSight(ObserverSession s, OcclusionSource source,
                                double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                AntiEspConfig cfg) {
        boolean strict = strictRaycast.getAsBoolean();
        int samples = cfg.losSamples();
        int rays = 0;
        int r = LineOfSightTester.anySampleClear(source, s.x, s.eyeY, s.z, minX, minY, minZ,
                maxX, maxY, maxZ, strict, samples);
        rays += Math.abs(r);
        if (r > 0) return rays;

        if (cfg.f5Enabled() && cfg.f5Distance() > 0.0) {
            double yawRad = Math.toRadians(s.yaw);
            double pitchRad = Math.toRadians(s.pitch);
            double cosP = Math.cos(pitchRad);
            double lx = -Math.sin(yawRad) * cosP;
            double ly = -Math.sin(pitchRad);
            double lz = Math.cos(yawRad) * cosP;
            // camera behind the observer (-look)
            if (LineOfSightTester.clipCamera(source, s.x, s.eyeY, s.z, -lx, -ly, -lz, cfg.f5Distance(), cfg.f5CollisionOffset(), strict, cameraScratch)) {
                int rb = LineOfSightTester.anySampleClear(source, cameraScratch[0], cameraScratch[1], cameraScratch[2],
                        minX, minY, minZ, maxX, maxY, maxZ, strict, samples);
                rays += Math.abs(rb);
                if (rb > 0) return rays;
            } else {
                rays += 2;
            }
            if (cfg.f5FrontView()) {
                if (LineOfSightTester.clipCamera(source, s.x, s.eyeY, s.z, lx, ly, lz, cfg.f5Distance(), cfg.f5CollisionOffset(), strict, cameraScratch)) {
                    int rf = LineOfSightTester.anySampleClear(source, cameraScratch[0], cameraScratch[1], cameraScratch[2],
                            minX, minY, minZ, maxX, maxY, maxZ, strict, samples);
                    rays += Math.abs(rf);
                    if (rf > 0) return rays;
                } else {
                    rays += 2;
                }
            }
        }
        return -rays;
    }

    /** Movement prediction: signed ray count from the extrapolated positions of both sides. */
    private int testPredicted(ObserverSession s, EntityGate gate, OcclusionSource source,
                              double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                              AntiEspConfig cfg, long now) {
        double lead = cfg.predictLeadTicks();
        double obsMoved = Math.abs(s.velX) + Math.abs(s.velY) + Math.abs(s.velZ);
        double tvx = gate.velX;
        double tvy = gate.velY;
        double tvz = gate.velZ;
        if (obsMoved < 1e-4 && Math.abs(tvx) + Math.abs(tvy) + Math.abs(tvz) < 1e-4) {
            return 0;
        }
        double pex = s.x + s.velX * lead;
        double pey = s.eyeY + s.velY * lead;
        double pez = s.z + s.velZ * lead;
        if (LineOfSightTester.isPointOccluded(source, pex, pey, pez)) {
            pex = s.x;
            pey = s.eyeY;
            pez = s.z;
        }
        double ox = clampD(tvx * lead, -4.0, 4.0);
        double oy = clampD(tvy * lead, -4.0, 4.0);
        double oz = clampD(tvz * lead, -4.0, 4.0);
        return LineOfSightTester.anySampleClear(source, pex, pey, pez,
                minX + ox, minY + oy, minZ + oz, maxX + ox, maxY + oy, maxZ + oz,
                strictRaycast.getAsBoolean(), cfg.losSamples());
    }

    private void updateGateVelocity(EntityGate gate, Entity e, long now) {
        if (gate.lastEvalTick != Long.MIN_VALUE) {
            long dt = now - gate.lastEvalTick;
            if (dt > 0 && dt <= 4) {
                double inv = 1.0 / dt;
                gate.velX = clampD((e.getX() - gate.lastTgtX) * inv, -2, 2);
                gate.velY = clampD((e.getY() - gate.lastTgtY) * inv, -2, 2);
                gate.velZ = clampD((e.getZ() - gate.lastTgtZ) * inv, -2, 2);
            } else {
                gate.velX = gate.velY = gate.velZ = 0;
            }
        }
    }

    private int[] visiblePassengers(ObserverSession s, Entity holder) {
        List<Entity> passengers = holder.getPassengers();
        if (passengers.isEmpty()) return EMPTY_INTS;
        int[] out = new int[passengers.size()];
        int n = 0;
        for (Entity p : passengers) {
            if (p == s.player) {
                out[n++] = p.getEntityId();
                continue;
            }
            EntityGate g = s.gates.get(p.getEntityId());
            if (g == null || g.mode() != GateMode.HIDDEN) {
                out[n++] = p.getEntityId();
            }
        }
        if (n == 0) return EMPTY_INTS;
        if (n == out.length) return out;
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    private static final int[] EMPTY_INTS = new int[0];

    private void publishHiddenBoxes(ObserverSession s) {
        List<HiddenBox> boxes = null;
        int hidden = 0;
        int filtered = 0;
        for (EntityGate g : s.gates.values()) {
            int mode = g.mode();
            if (mode == GateMode.HIDDEN) {
                hidden++;
                filtered++;
                if (g.entity instanceof Entity e && e.isValid()) {
                    double w = e.getWidth();
                    double h = e.getHeight();
                    if (boxes == null) boxes = new ArrayList<>(8);
                    boxes.add(new HiddenBox(e.getX() - w * 0.5, e.getY(), e.getZ() - w * 0.5,
                            e.getX() + w * 0.5, e.getY() + h, e.getZ() + w * 0.5));
                }
            } else if (mode == GateMode.STRIPPED) {
                filtered++;
            }
        }
        s.hiddenCount = hidden;
        s.filteredCount = filtered;
        s.hiddenBoxes = boxes == null ? new HiddenBox[0] : boxes.toArray(new HiddenBox[0]);
    }

    private static boolean isInvisible(Entity e) {
        return e.isInvisible() || (e instanceof LivingEntity le && le.hasPotionEffect(PotionEffectType.INVISIBILITY));
    }

    private static boolean isTrackedBy(Entity entity, Player observer) {
        return dev.serverdev.vision.core.compat.VisionCompat.isTrackedBy(entity, observer);
    }

    private static boolean isGlowing(Entity e) {
        return e.isGlowing() || (e instanceof LivingEntity le && le.hasPotionEffect(PotionEffectType.GLOWING));
    }

    private static boolean wouldShowNametag(Entity e) {
        if (e instanceof Player p) {
            return !p.isSneaking() && p.getGameMode() != GameMode.SPECTATOR && !isInvisible(p);
        }
        if (e instanceof LivingEntity le) {
            return le.isCustomNameVisible() && le.getCustomName() != null && !isInvisible(le);
        }
        return false;
    }

    private static double clampD(double v, double min, double max) {
        return v < min ? min : Math.min(v, max);
    }

    private static double sq(double v) {
        return v * v;
    }

    // ------------------------------------------------------------------ config / API

    public void reload(AntiEspConfig newConfig) {
        this.config = newConfig;
        cache.setTtlTicks(newConfig.sectionTtlTicks());
        for (ObserverSession s : sessions.values()) {
            for (EntityGate g : s.gates.values()) {
                g.hasLastEval = false;
                g.machine.reset(VisibilityStateMachine.fromGateMode(g.mode()));
            }
            s.dirtyAll = true;
        }
    }

    /** Removes and reveals every gate (plugin disable). */
    public void shutdown() {
        for (ObserverSession s : sessions.values()) {
            if (!s.passthrough) {
                try {
                    enablePassthrough(s);
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("AntiESP: could not resend entities while disabling for "
                            + s.uuid + ": " + e.getMessage());
                }
            }
        }
        sessions.clear();
    }

    public void addPacketsDropped(long n) {
        statPacketsDropped += n;
    }

    /** Debug hook for the packet layer (only called when diagnostics.debug-log is on). */
    public void debugPacket(String message) {
        if (config.debugLog()) plugin.getLogger().info("[debug] " + message);
    }

    @Override
    public TargetState getState(Player observer, Entity target) {
        if (observer == null || target == null) return TargetState.UNMANAGED;
        ObserverSession s = sessions.get(observer.getUniqueId());
        if (s == null || s.passthrough) return TargetState.UNMANAGED;
        EntityGate g = s.gates.get(target.getEntityId());
        if (g == null || g.entity != target) return TargetState.UNMANAGED;
        switch (g.mode()) {
            case GateMode.VISIBLE:
                return TargetState.VISIBLE;
            case GateMode.STRIPPED:
                return TargetState.STRIPPED;
            default:
                return TargetState.HIDDEN;
        }
    }

    @Override
    public void requestRecheck(Player observer) {
        ObserverSession s = sessions.get(observer.getUniqueId());
        if (s != null) s.dirtyAll = true;
    }

    @Override
    public void requestRecheck(Entity target) {
        markTargetDirty(target);
    }

    @Override
    public boolean isBypassed(Player observer) {
        ObserverSession s = sessions.get(observer.getUniqueId());
        return s == null || s.passthrough;
    }

    /** Forces an immediate evaluation pass (used by tests/commands). */
    public void forceEvaluate() {
        AntiEspConfig cfg = config;
        if (!cfg.enabled()) return;
        for (ObserverSession s : sessions.values()) {
            if (s.passthrough) continue;
            refreshSession(s, cfg);
            if (!s.passthrough) evaluateSessionImmediate(s);
        }
    }

    // ------------------------------------------------------------------ diagnostics

    public String diagnostics() {
        long evalAvg = statEvalPasses == 0 ? 0 : statEvalNanos / statEvalPasses;
        return "sessions=" + sessions.size()
                + " rays=" + statRays
                + " evals=" + statEvaluations
                + " transitions=" + statTransitions
                + " (hide=" + statHide + " show=" + statShow + " strip=" + statStrip + ")"
                + " packetsDropped=" + statPacketsDropped
                + " budgetSkips=" + statBudgetSkips
                + " evalPasses=" + statEvalPasses
                + " avgEvalUs=" + (evalAvg / 1000)
                + " maxEvalUs=" + (statEvalMaxNanos / 1000)
                + " sectionBuilds=" + cache.sectionBuilds()
                + " ttlRebuilds=" + cache.ttlRebuilds()
                + " cachedChunks=" + cache.cachedChunks();
    }

    public Map<UUID, ObserverSession> sessionMap() {
        return sessions;
    }

    public long statRays() {
        return statRays;
    }

    public long statEvaluations() {
        return statEvaluations;
    }

    public long statTransitions() {
        return statTransitions;
    }

    public long statEvalPasses() {
        return statEvalPasses;
    }

    public long statEvalNanos() {
        return statEvalNanos;
    }

}



