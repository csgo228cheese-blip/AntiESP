package dev.serverdev.antiesp.core;

import dev.serverdev.antiesp.config.AntiEspConfig.PlayerThroughWalls;

/**
 * Pure rules for the player-specific visibility gate.
 *
 * <p>AntiESP never sends information about a player beyond the configured nameplate radius.
 * There is no sneaking radius reduction: the radius is the same whether the target sneaks or
 * not. Inside that radius a player can be seen through walls only while the client would
 * render their nameplate (not sneaking, not invisible, not a spectator). If the nameplate is
 * hidden (sneaking, invisibility, etc.), terrain occlusion applies instead: the player is
 * visible with a clear line of sight and hidden behind landscape.</p>
 */
public final class PlayerVisibilityPolicy {
    private PlayerVisibilityPolicy() {
    }

    /** Nameplate radius for a player target; sneaking does not shorten it. */
    public static double nametagRadius(double normalRadius) {
        return Math.max(0.0, normalRadius);
    }

    public static boolean withinNametagRadius(double distanceSq, double normalRadius) {
        double radius = nametagRadius(normalRadius);
        return distanceSq <= radius * radius;
    }

    /** True when the target's own nameplate would be rendered: not sneaking, invisible or spectator. */
    public static boolean nametagVisible(boolean sneaking, boolean invisible, boolean spectator) {
        return !sneaking && !invisible && !spectator;
    }

    /** True when the player must be hidden only because of the nameplate radius gate. */
    public static boolean hiddenByRadius(boolean glowing, boolean nametagGate, boolean withinRadius) {
        return !glowing && nametagGate && !withinRadius;
    }

    /** True when an occluded player inside the radius should be sent at all. */
    public static boolean showsThroughWalls(boolean glowing, boolean nametagGate, boolean withinRadius,
                                            boolean nametagVisible, PlayerThroughWalls policy) {
        if (glowing) {
            return true;
        }
        if (nametagGate && !withinRadius) {
            return false;
        }
        return nametagVisible && policy != PlayerThroughWalls.HIDE;
    }

    /** True when an occluded player inside the radius is shown without equipment/effects. */
    public static boolean strippedThroughWalls(boolean glowing, boolean nametagGate, boolean withinRadius,
                                               boolean nametagVisible, PlayerThroughWalls policy) {
        return !glowing && withinRadius && nametagVisible && policy == PlayerThroughWalls.NAKED;
    }
}
