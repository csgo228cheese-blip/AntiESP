package dev.serverdev.antiesp.core;

import dev.serverdev.antiesp.config.AntiEspConfig.PlayerThroughWalls;

/**
 * Pure rules for the player-specific visibility gate.
 *
 * <p>Vanilla clients only render a player nameplate while the target is within ~64 blocks
 * (32 blocks while the target sneaks; the client uses {@code isDiscrete()}, i.e. the sneak
 * key). Entity Distance does not change this limit: it scales the model render distance, not
 * the nameplate cutoff. AntiESP therefore never sends information about a player beyond the
 * configured nameplate radius. Inside that radius a player may be seen through walls, but the
 * armour and effects are stripped because they are not physically visible through a wall.</p>
 */
public final class PlayerVisibilityPolicy {
    private PlayerVisibilityPolicy() {
    }

    /** Effective nameplate radius for a target: 64 blocks normally, 32 while sneaking by default. */
    public static double nametagRadius(boolean sneaking, double normalRadius, double sneakingRadius) {
        double normal = Math.max(0.0, normalRadius);
        if (!sneaking) {
            return normal;
        }
        return Math.max(0.0, Math.min(sneakingRadius, normal));
    }

    public static boolean withinNametagRadius(double distanceSq, boolean sneaking,
                                              double normalRadius, double sneakingRadius) {
        double radius = nametagRadius(sneaking, normalRadius, sneakingRadius);
        return distanceSq <= radius * radius;
    }

    /** True when the player must be hidden only because of the nameplate radius gate. */
    public static boolean hiddenByRadius(boolean glowing, boolean nametagGate, boolean withinRadius) {
        return !glowing && nametagGate && !withinRadius;
    }

    /** True when an occluded player inside the radius should be sent at all. */
    public static boolean showsThroughWalls(boolean glowing, boolean nametagGate, boolean withinRadius,
                                            PlayerThroughWalls policy) {
        if (glowing) {
            return true;
        }
        if (nametagGate && !withinRadius) {
            return false;
        }
        return policy != PlayerThroughWalls.HIDE;
    }

    /** True when an occluded player inside the radius is shown without equipment/effects. */
    public static boolean strippedThroughWalls(boolean glowing, boolean nametagGate, boolean withinRadius,
                                               PlayerThroughWalls policy) {
        return !glowing && withinRadius && policy == PlayerThroughWalls.NAKED;
    }
}
