package dev.serverdev.antiesp.core;

import dev.serverdev.antiesp.config.AntiEspConfig.PlayerThroughWalls;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerVisibilityPolicyTest {
    @Test
    void sneakingDoesNotReduceNametagRadius() {
        assertEquals(64.0, PlayerVisibilityPolicy.nametagRadius(64.0));
        assertEquals(0.0, PlayerVisibilityPolicy.nametagRadius(-5.0));
        assertTrue(PlayerVisibilityPolicy.withinNametagRadius(64.0 * 64.0, 64.0));
        assertFalse(PlayerVisibilityPolicy.withinNametagRadius(64.01 * 64.01, 64.0));
    }

    @Test
    void nametagVisibleOnlyWhenNotSneakingInvisibleOrSpectator() {
        assertTrue(PlayerVisibilityPolicy.nametagVisible(false, false, false));
        assertFalse(PlayerVisibilityPolicy.nametagVisible(true, false, false), "sneaking hides the nameplate");
        assertFalse(PlayerVisibilityPolicy.nametagVisible(false, true, false), "invisible has no nameplate");
        assertFalse(PlayerVisibilityPolicy.nametagVisible(false, false, true), "spectator has no nameplate");
    }

    @Test
    void invisibleOrVisiblePlayerBeyondRadiusIsHiddenUnlessGlowing() {
        assertTrue(PlayerVisibilityPolicy.hiddenByRadius(false, true, false));
        assertFalse(PlayerVisibilityPolicy.hiddenByRadius(false, true, true));
        assertFalse(PlayerVisibilityPolicy.hiddenByRadius(false, false, false));
        assertFalse(PlayerVisibilityPolicy.hiddenByRadius(true, true, false), "glowing entities are never hidden");
    }

    @Test
    void throughWallsPolicyMatchesModesOnlyWhenNametagIsVisible() {
        // NAKED: shown through walls inside the radius while the nameplate is visible
        assertTrue(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, true, PlayerThroughWalls.NAKED));
        assertTrue(PlayerVisibilityPolicy.strippedThroughWalls(false, true, true, true, PlayerThroughWalls.NAKED));
        assertFalse(PlayerVisibilityPolicy.showsThroughWalls(false, true, false, true, PlayerThroughWalls.NAKED));
        // sneaking/invisible: terrain line of sight decides, never through-wall shortcut
        assertFalse(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, false, PlayerThroughWalls.NAKED));
        assertFalse(PlayerVisibilityPolicy.strippedThroughWalls(false, true, true, false, PlayerThroughWalls.NAKED));
        assertFalse(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, false, PlayerThroughWalls.FULL));
        // HIDE: never shown while occluded
        assertFalse(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, true, PlayerThroughWalls.HIDE));
        // FULL: shown with equipment, not stripped
        assertTrue(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, true, PlayerThroughWalls.FULL));
        assertFalse(PlayerVisibilityPolicy.strippedThroughWalls(false, true, true, true, PlayerThroughWalls.FULL));
        // glowing bypasses every policy and is never stripped
        assertTrue(PlayerVisibilityPolicy.showsThroughWalls(true, true, false, false, PlayerThroughWalls.HIDE));
        assertFalse(PlayerVisibilityPolicy.strippedThroughWalls(true, true, true, true, PlayerThroughWalls.NAKED));
    }
}
