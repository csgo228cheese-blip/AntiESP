package dev.serverdev.antiesp.bukkit;

import java.util.ArrayList;
import java.util.Objects;
import java.util.UUID;

/**
 * Per-observer line-of-sight cluster cache.
 *
 * <p>Targets with the same hitbox dimensions whose positions are within
 * {@link #CLUSTER_RADIUS} blocks of a tested representative share that ray
 * result. The cache survives across evaluation passes and immediate spawn
 * evaluations while the observer viewpoint, velocity, world block cache and
 * config are unchanged, so a burst of hundreds of identical mobs spawned in one
 * place costs one dense LOS grid instead of hundreds.</p>
 *
 * <p>Main thread only. Any change of viewpoint, configuration or occluders
 * clears the cache; the 0.5-block position tolerance is a deliberate,
 * small approximation.</p>
 */
final class LosClusterCache {
    static final double CLUSTER_RADIUS = 0.5;
    static final double CLUSTER_RADIUS_SQ = CLUSTER_RADIUS * CLUSTER_RADIUS;
    private static final double HITBOX_DIMENSION_EPSILON = 1e-4;
    private static final double POSITION_EPSILON = 1e-4;
    private static final double ANGLE_EPSILON = 1e-3;
    private static final int MAX_CLUSTERS = 2048;

    static final class Decision {
        final double width;
        final double height;
        final double x, y, z;
        final boolean visible;
        final boolean predictedVisible;

        Decision(double width, double height, double x, double y, double z,
                 boolean visible, boolean predictedVisible) {
            this.width = width;
            this.height = height;
            this.x = x;
            this.y = y;
            this.z = z;
            this.visible = visible;
            this.predictedVisible = predictedVisible;
        }
    }

    private final ArrayList<Decision> clusters = new ArrayList<>(16);
    private boolean valid;
    private Object config;
    private UUID worldId;
    private long blockStamp;
    private boolean strict;
    private boolean f5;
    private double ex, ey, ez;
    private double yaw, pitch;
    private double vx, vy, vz;

    /**
     * Makes the cache valid for the given observer view and returns true when
     * the previous entries are still usable.
     */
    boolean prepare(Object newConfig, UUID newWorldId, long newBlockStamp, boolean newStrict,
                    double newEx, double newEy, double newEz, double newYaw, double newPitch,
                    double newVx, double newVy, double newVz, boolean newF5) {
        boolean same = valid
                && config == newConfig
                && Objects.equals(worldId, newWorldId)
                && blockStamp == newBlockStamp
                && strict == newStrict
                && f5 == newF5
                && close(ex, newEx) && close(ey, newEy) && close(ez, newEz)
                && (!newF5 || (closeAngle(yaw, newYaw) && closeAngle(pitch, newPitch)))
                && close(vx, newVx) && close(vy, newVy) && close(vz, newVz);
        if (!same) {
            clusters.clear();
            valid = true;
            config = newConfig;
            worldId = newWorldId;
            blockStamp = newBlockStamp;
            strict = newStrict;
            f5 = newF5;
            ex = newEx;
            ey = newEy;
            ez = newEz;
            yaw = newYaw;
            pitch = newPitch;
            vx = newVx;
            vy = newVy;
            vz = newVz;
        }
        return same;
    }

    void clear() {
        valid = false;
        clusters.clear();
    }

    Decision find(double width, double height, double x, double y, double z) {
        for (int i = 0, size = clusters.size(); i < size; i++) {
            Decision cluster = clusters.get(i);
            if (Math.abs(cluster.width - width) > HITBOX_DIMENSION_EPSILON
                    || Math.abs(cluster.height - height) > HITBOX_DIMENSION_EPSILON) {
                continue;
            }
            double dx = cluster.x - x;
            double dy = cluster.y - y;
            double dz = cluster.z - z;
            if (dx * dx + dy * dy + dz * dz <= CLUSTER_RADIUS_SQ) {
                return cluster;
            }
        }
        return null;
    }

    void add(double width, double height, double x, double y, double z,
             boolean visible, boolean predictedVisible) {
        if (clusters.size() >= MAX_CLUSTERS) {
            clusters.clear();
        }
        clusters.add(new Decision(width, height, x, y, z, visible, predictedVisible));
    }

    int size() {
        return clusters.size();
    }

    private static boolean close(double a, double b) {
        return Math.abs(a - b) <= POSITION_EPSILON;
    }

    private static boolean closeAngle(double a, double b) {
        return Math.abs(a - b) <= ANGLE_EPSILON;
    }
}
