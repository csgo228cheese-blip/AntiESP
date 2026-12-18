package dev.serverdev.antiesp.core;

import dev.serverdev.antiesp.config.AntiEspConfig.PlayerThroughWalls;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerVisibilityPolicyTest {
    @Test
    void normalNametagRadiusIsSixtyFourAndSneakingIsThirtyTwo() {
        assertEquals(64.0, PlayerVisibilityPolicy.nametagRadius(false, 64.0, 32.0));
        assertEquals(32.0, PlayerVisibilityPolicy.nametagRadius(true, 64.0, 32.0));
        assertTrue(PlayerVisibilityPolicy.withinNametagRadius(64.0 * 64.0, false, 64.0, 32.0));
        assertFalse(PlayerVisibilityPolicy.withinNametagRadius(64.01 * 64.01, false, 64.0, 32.0));
        assertTrue(PlayerVisibilityPolicy.withinNametagRadius(32.0 * 32.0, true, 64.0, 32.0));
        assertFalse(PlayerVisibilityPolicy.withinNametagRadius(32.01 * 32.01, true, 64.0, 32.0));
    }

    @Test
    void sneakingRadiusNeverExceedsNormalRadius() {
        assertEquals(64.0, PlayerVisibilityPolicy.nametagRadius(true, 64.0, 128.0));
        assertEquals(0.0, PlayerVisibilityPolicy.nametagRadius(true, 64.0, -5.0));
    }

    @Test
    void invisibleOrVisiblePlayerBeyondRadiusIsHiddenUnlessGlowing() {
        assertTrue(PlayerVisibilityPolicy.hiddenByRadius(false, true, false));
        assertFalse(PlayerVisibilityPolicy.hiddenByRadius(false, true, true));
        assertFalse(PlayerVisibilityPolicy.hiddenByRadius(false, false, false));
        assertFalse(PlayerVisibilityPolicy.hiddenByRadius(true, true, false), "glowing entities are never hidden");
    }

    @Test
    void throughWallsPolicyMatchesModes() {
        // NAKED: shown through walls inside the radius, hidden outside it
        assertTrue(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, PlayerThroughWalls.NAKED));
        assertTrue(PlayerVisibilityPolicy.strippedThroughWalls(false, true, true, PlayerThroughWalls.NAKED));
        assertFalse(PlayerVisibilityPolicy.showsThroughWalls(false, true, false, PlayerThroughWalls.NAKED));
        // HIDE: never shown while occluded
        assertFalse(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, PlayerThroughWalls.HIDE));
        // FULL: shown with equipment, not stripped
        assertTrue(PlayerVisibilityPolicy.showsThroughWalls(false, true, true, PlayerThroughWalls.FULL));
        assertFalse(PlayerVisibilityPolicy.strippedThroughWalls(false, true, true, PlayerThroughWalls.FULL));
        // glowing bypasses every policy and is never stripped
        assertTrue(PlayerVisibilityPolicy.showsThroughWalls(true, true, false, PlayerThroughWalls.HIDE));
        assertFalse(PlayerVisibilityPolicy.strippedThroughWalls(true, true, true, PlayerThroughWalls.NAKED));
    }
}
