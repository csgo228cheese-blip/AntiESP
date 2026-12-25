package dev.serverdev.antiesp.bukkit;

import dev.serverdev.antiesp.core.EntityGate;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Everything AntiESP tracks for one online observer. Hot-path fields read by the packet thread are
 * volatile / concurrent; the remaining fields are only touched on the server main thread.
 */
public final class ObserverSession {
    public final UUID uuid;
    public final Player player;

    /** entityId -> gate. Read lock-free by the packet thread. */
    public final ConcurrentHashMap<Integer, EntityGate> gates = new ConcurrentHashMap<>();
    /** player UUID -> gate, for locator-bar waypoint suppression. Only populated for player targets. */
    public final ConcurrentHashMap<UUID, EntityGate> playerGates = new ConcurrentHashMap<>();
    /** Spawn packets seen by the packet thread for entities that had no gate yet (bias-to-hide fallback). */
    public final ConcurrentLinkedQueue<Integer> unknownSpawns = new ConcurrentLinkedQueue<>();

    /** True when no packet filtering is active for this observer (bypass, disabled world, plugin off). */
    public volatile boolean passthrough = true;
    /** Number of gates in HIDDEN or STRIPPED state (0 lets the packet thread skip leak filtering). */
    public volatile int filteredCount = 0;
    /** Bounding boxes of HIDDEN entities, rebuilt each evaluation pass on the main thread. */
    public volatile HiddenBox[] hiddenBoxes = new HiddenBox[0];
    /** Number of gates in HIDDEN state. */
    public volatile int hiddenCount = 0;

    // ---- main thread only ----
    public World world;
    public UUID worldId;
    public String worldName;
    public double x, y, z, eyeX, eyeY, eyeZ, yaw, pitch;
    public double velX, velY, velZ;
    public boolean blindness;
    public boolean eyeInLava;
    public double lastSampleX, lastSampleY, lastSampleZ;
    public long lastSampleTick = Long.MIN_VALUE;
    public long lastSweepTick = Long.MIN_VALUE;
    public double lastEvalEyeX, lastEvalEyeY, lastEvalEyeZ, lastEvalYaw, lastEvalPitch;
    public boolean hasEvalSnapshot;
    public boolean dirtyAll = true;
    public int cursor;
    public long revealWindowStartNanos;
    public int revealsInWindow;
    public long blockedByBudget;
    public long raysSpent;
    /** LOS results shared by targets of the same hitbox within 0.5 blocks; invalidated by view/occluder changes. */
    final LosClusterCache losClusterCache = new LosClusterCache();
    final ObserverCameras cameras = new ObserverCameras();

    public ObserverSession(UUID uuid, Player player) {
        this.uuid = uuid;
        this.player = player;
    }

    public void clearGates() {
        gates.clear();
        playerGates.clear();
        filteredCount = 0;
        hiddenCount = 0;
        hiddenBoxes = new HiddenBox[0];
        unknownSpawns.clear();
        lastSweepTick = Long.MIN_VALUE;
        losClusterCache.clear();
    }
}
