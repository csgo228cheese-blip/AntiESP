package dev.serverdev.antiesp.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AntiEspConfigTest {
    private static AntiEspConfig load(String yaml) {
        YamlConfiguration configuration = new YamlConfiguration();
        try {
            configuration.loadFromString(yaml);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return AntiEspConfig.load(configuration);
    }

    @Test
    void defaultsMatchTheDocumentedScenarios() {
        AntiEspConfig cfg = load("enabled: true\n");
        assertEquals(AntiEspConfig.TargetMode.ALL, cfg.targetMode());
        assertEquals(AntiEspConfig.PlayerThroughWalls.NAKED, cfg.playerThroughWalls());
        assertTrue(cfg.playerNametagGate());
        assertEquals(64.0, cfg.playerNametagRadius());
        assertEquals(128.0, cfg.maxDistance(), "mob scan radius covers the default server tracking range");
        assertTrue(cfg.surfaceKeepVisible(), "surface mobs stay visible by default");
        assertFalse(cfg.isWorldDisabled("world"));
        assertTrue(cfg.isWorldDisabled("world_nether"), "Nether is disabled by default");
        assertTrue(cfg.isWorldDisabled("world_the_end"), "End is disabled by default");
        assertTrue(cfg.isWorldDisabled("custom_nether"), "renamed Nether dimensions follow the default");
        assertFalse(cfg.isWorldDisabled("custom_world"));
        assertFalse(cfg.mobsAlwaysHideBelowSurface());
        assertTrue(cfg.glowingThroughWalls());
        assertEquals(2, cfg.hideAfterChecks());
        assertEquals(0L, cfg.sectionTtlTicks());
        assertEquals(AntiEspConfig.ObserverSpectatorPolicy.HIDE, cfg.observerSpectator(),
                "spectators must not bypass entity occlusion by default");
        assertEquals(4800, cfg.maxRaysPerTick());
        assertEquals(81, cfg.losSamples());
    }

    @Test
    void losSamplesAreClampedAndConfigurable() {
        assertEquals(64, load("performance:\n  los-samples: 64\n").losSamples());
        assertEquals(9, load("performance:\n  los-samples: 1\n").losSamples());
        assertEquals(1024, load("performance:\n  los-samples: 99999\n").losSamples());
    }

    @Test
    void targetModesControlPlayersAndMobs() {
        AntiEspConfig all = load("targets:\n  mode: ALL\n");
        assertTrue(all.isTypeManaged(EntityType.PLAYER));
        assertTrue(all.isTypeManaged(EntityType.ZOMBIE));

        AntiEspConfig mobsOnly = load("targets:\n  mode: MOBS_ONLY\n");
        assertFalse(mobsOnly.isTypeManaged(EntityType.PLAYER));
        assertTrue(mobsOnly.isTypeManaged(EntityType.ZOMBIE));
        assertFalse(mobsOnly.isTypeManaged(EntityType.ITEM), "loot drops are always visible");
        assertFalse(mobsOnly.isTypeManaged(EntityType.EXPERIENCE_ORB), "xp orbs are always visible");

        AntiEspConfig off = load("targets:\n  mode: OFF\n");
        assertFalse(off.isTypeManaged(EntityType.PLAYER));
        assertFalse(off.isTypeManaged(EntityType.ZOMBIE));
        assertTrue(off.targetsOff());

        AntiEspConfig legacy = load("targets:\n  mode: PLAYERS_ONLY\n");
        assertTrue(legacy.isTypeManaged(EntityType.PLAYER));
        assertFalse(legacy.isTypeManaged(EntityType.ZOMBIE));
    }

    @Test
    void playerAndMobScenariosAreConfigurable() {
        AntiEspConfig cfg = load("""
                players:
                  nametag-gate: true
                  nametag-radius: 96
                  through-walls: HIDE
                mobs:
                  always-hide-below-surface: false
                targets:
                  glowing-through-walls: false
                """);
        assertEquals(96.0, cfg.playerNametagRadius());
        assertEquals(AntiEspConfig.PlayerThroughWalls.HIDE, cfg.playerThroughWalls());
        assertFalse(cfg.mobsAlwaysHideBelowSurface());
        assertFalse(cfg.glowingThroughWalls());
    }

    @Test
    void radiiAreClamped() {
        AntiEspConfig cfg = load("""
                players:
                  nametag-radius: 4
                """);
        assertEquals(16.0, cfg.playerNametagRadius(), "nametag radius has a sane lower bound");
    }

    @Test
    void netherAndEndCanBeEnabledExplicitlyInWorlds() {
        AntiEspConfig cfg = load("""
                worlds:
                  world_nether:
                    enabled: true
                  world_the_end:
                    enabled: true
                """);
        assertFalse(cfg.isWorldDisabled("world_nether"));
        assertFalse(cfg.isWorldDisabled("world_the_end"));
        assertFalse(cfg.isWorldDisabled("world"));
    }

    @Test
    void invalidEnumFallsBackToSafeDefault() {
        AntiEspConfig cfg = load("targets:\n  mode: SOMETHING_ELSE\nplayers:\n  through-walls: NOPE\n");
        assertEquals(AntiEspConfig.TargetMode.ALL, cfg.targetMode());
        assertEquals(AntiEspConfig.PlayerThroughWalls.NAKED, cfg.playerThroughWalls());
    }
}
