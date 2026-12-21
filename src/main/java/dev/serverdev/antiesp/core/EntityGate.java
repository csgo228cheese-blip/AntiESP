package dev.serverdev.antiesp.core;

import java.util.UUID;

/**
 * Per (observer, target entity-id) gate shared between the server main thread (state decisions,
 * synthetic packets) and the Netty packet thread (pass / drop / rewrite / flag updates).
 *
 * <p>Fast path fields are volatile and read without locking by the packet thread. Transitions that
 * involve sending or suppressing packets are serialized on this object's monitor between the main
 * thread and the packet thread (spawn/destroy only; per-tick movement packets are lock-free).
 */
public final class EntityGate {
    public final int entityId;
    public final UUID entityUuid;

    /** One of {@link GateMode}. */
    private volatile int mode;
    /** True while the server considers the entity spawned for this observer (spawn seen, destroy not yet). */
    private volatile boolean serverTracked;
    /** True while the client has the entity spawned. */
    private volatile boolean clientTracked;
    /** objectData field of the original spawn_entity packet (painting direction, projectile owner, ...). */
    private volatile int spawnObjectData;
    /** True for player targets; visible players receive decoy info instead of real values. */
    private volatile boolean playerTarget;
    /** Set by the packet thread when the server destroys the entity. */
    private volatile boolean serverRemoved;
    /** Last tracked waypoint for this player target (TrackedWaypoint), used to suppress the locator bar. */
    private volatile Object waypoint;
    private volatile int waypointOperation;

    // ---- main-thread only (no synchronization needed) ----
    /** Opaque Bukkit Entity reference owned by the engine. */
    public Object entity;
    public VisibilityStateMachine machine;
    public int entityTypeOrdinal = -1;
    public long lastEvalTick = Long.MIN_VALUE;
    public double lastObsX, lastObsY, lastObsZ, lastObsYaw, lastObsPitch;
    public double lastTgtX, lastTgtY, lastTgtZ, lastTgtW, lastTgtH;
    /** Estimated target velocity in blocks/tick, sampled between evaluations (used by prediction). */
    public double velX, velY, velZ;
    public boolean hasLastEval;
    public boolean hideLatched;
    public long lastTransitionTick = Long.MIN_VALUE;

    public EntityGate(int entityId, UUID entityUuid, int initialMode) {
        this.entityId = entityId;
        this.entityUuid = entityUuid;
        this.mode = initialMode;
        this.machine = new VisibilityStateMachine(VisibilityStateMachine.fromGateMode(initialMode));
    }

    public int mode() {
        return mode;
    }

    public void setModeRaw(int mode) {
        this.mode = mode;
    }

    public boolean serverTracked() {
        return serverTracked;
    }

    public boolean clientTracked() {
        return clientTracked;
    }

    public boolean serverRemoved() {
        return serverRemoved;
    }

    public int spawnObjectData() {
        return spawnObjectData;
    }

    public boolean playerTarget() {
        return playerTarget;
    }

    public void setPlayerTarget(boolean playerTarget) {
        this.playerTarget = playerTarget;
    }

    public void setWaypoint(Object waypoint, int operation) {
        this.waypoint = waypoint;
        this.waypointOperation = operation;
    }

    public Object waypoint() {
        return waypoint;
    }

    public int waypointOperation() {
        return waypointOperation;
    }

    /**
     * Handles an intercepted spawn packet. Returns true if the spawn should reach the client.
     */
    public synchronized boolean onServerSpawn() {
        serverTracked = true;
        serverRemoved = false;
        if (mode == GateMode.HIDDEN) {
            clientTracked = false;
            return false;
        }
        clientTracked = true;
        return true;
    }

    /** Records the objectData of the spawn packet (parsed by the packet thread, no wrapper allocation). */
    public void recordSpawnObjectData(int data) {
        if (data != spawnObjectData) spawnObjectData = data;
    }

    /**
     * Main thread: initialises tracking flags for gates created outside the spawn packet path
     * (observer join / world change / plugin enable, where the client may already have the entity).
     */
    public synchronized void assumeExisting(boolean serverTracked, boolean clientTracked) {
        this.serverTracked = serverTracked;
        this.clientTracked = clientTracked;
    }

    /** Main thread: roll back the optimistic clientTracked flag if the synthetic spawn bundle failed. */
    public synchronized void failSpawnBundle() {
        this.clientTracked = false;
    }

    /** Called by the packet thread when the server sends destroy_entities for this gate. */
    public synchronized void onServerDestroy() {
        serverTracked = false;
        clientTracked = false;
        serverRemoved = true;
    }

    /**
     * Main thread: switch to VISIBLE/STRIPPED/HIDDEN w.r.t. the client. Returns an action code that tells
     * the engine what to do after this call:
     * <ul>
     *   <li>{@link #TRANSITION_NONE} - nothing to send</li>
     *   <li>{@link #TRANSITION_SEND_DESTROY} - the client currently has the entity and it must be destroyed</li>
     *   <li>{@link #TRANSITION_SEND_SPAWN_BUNDLE} - the client must receive a full spawn bundle</li>
     * </ul>
     * The mode is updated before returning so that packets racing with the transition are dropped.
     */
    public static final int TRANSITION_NONE = 0;
    public static final int TRANSITION_SEND_DESTROY = 1;
    public static final int TRANSITION_SEND_SPAWN_BUNDLE = 2;

    public synchronized int beginTransition(int newMode) {
        int old = this.mode;
        if (old == newMode) return TRANSITION_NONE;
        this.mode = newMode;
        if (newMode == GateMode.HIDDEN) {
            if (clientTracked) {
                clientTracked = false;
                return TRANSITION_SEND_DESTROY;
            }
            return TRANSITION_NONE;
        }
        // VISIBLE or STRIPPED
        if (!serverTracked) {
            // server has not spawned it for this observer (yet) - nothing to send, packet thread will
            // pass the natural spawn when it arrives.
            return TRANSITION_NONE;
        }
        if (!clientTracked && old == GateMode.HIDDEN) {
            clientTracked = true;
            return TRANSITION_SEND_SPAWN_BUNDLE;
        }
        return TRANSITION_NONE;
    }

    /** Main thread: mark the gate as removed after the server destroyed the entity or entity vanished. */
    public synchronized void markDead() {
        serverTracked = false;
        clientTracked = false;
        serverRemoved = true;
        mode = GateMode.HIDDEN;
    }
}
