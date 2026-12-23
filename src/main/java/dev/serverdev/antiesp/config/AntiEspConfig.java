package dev.serverdev.antiesp.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Typed, validated, immutable configuration. Parsed once from config.yml into nested records and
 * published atomically on reload; no code reads YAML keys at runtime.
 */
public record AntiEspConfig(
        int configVersion,
        boolean enabled,
        Performance performance,
        Visibility visibility,
        ThirdPerson thirdPerson,
        Prediction prediction,
        Targets targets,
        Players players,
        Mobs mobs,
        Nametag nametag,
        Leaks leaks,
        Surface surface,
        Cache cache,
        Access access,
        Map<String, WorldOptions> worlds,
        Diagnostics diagnostics) {

    public enum ObserverSpectatorPolicy { BYPASS, HIDE }
    /**
     * ALL - players and non-player entities are managed.
     * PLAYERS_ONLY - legacy alias kept for old configs; only players are managed.
     * MOBS_ONLY - every non-player entity is managed, players are never touched.
     * OFF - AntiESP does not filter anything.
     */
    public enum TargetMode { ALL, PLAYERS_ONLY, MOBS_ONLY, OFF }
    public enum TargetSpectatorPolicy { HIDE, SHOW }
    public enum InvisiblePolicy { NORMAL, HIDE_ALWAYS }
    public enum NametagPolicy { HIDE, NAMETAG }
    /**
     * What an observer sees of a player target that is inside the nametag radius but does
     * not have a clear line of sight.
     * NAKED - the player is shown without equipment and effects (armour cannot be seen
     *         through walls, so it is not sent).
     * HIDE - the player is hidden until line of sight is clear.
     * FULL - the player is shown with equipment/effects like a visible target.
     */
    public enum PlayerThroughWalls { NAKED, HIDE, FULL }

    public record Performance(int checkIntervalTicks, int maxRaysPerTick, int maxRevealsPerSecondPerObserver,
                              int losSamples) {
        public static final int DEFAULT_LOS_SAMPLES = 81;

        public Performance {
            checkIntervalTicks = clampInt(checkIntervalTicks, 1, 20);
            maxRaysPerTick = clampInt(maxRaysPerTick, 200, 1_000_000);
            maxRevealsPerSecondPerObserver = clampInt(maxRevealsPerSecondPerObserver, 1, 1000);
            losSamples = clampInt(losSamples, 9, 1024);
        }

        /** Legacy constructor using the default dense LOS sample grid. */
        public Performance(int checkIntervalTicks, int maxRaysPerTick, int maxRevealsPerSecondPerObserver) {
            this(checkIntervalTicks, maxRaysPerTick, maxRevealsPerSecondPerObserver, DEFAULT_LOS_SAMPLES);
        }
    }

    public record Visibility(double maxDistance, double minDistance, int hideAfterBlockedChecks,
                             int showAfterVisibleChecks, Set<String> disabledWorlds,
                             ObserverSpectatorPolicy observerSpectator, Blindness blindness, LavaFog lavaFog) {
        public Visibility {
            maxDistance = clampDouble(maxDistance, 8.0, 512.0);
            minDistance = clampDouble(minDistance, 0.0, 8.0);
            hideAfterBlockedChecks = clampInt(hideAfterBlockedChecks, 1, 20);
            showAfterVisibleChecks = clampInt(showAfterVisibleChecks, 1, 20);
            disabledWorlds = disabledWorlds == null ? Set.of() : Collections.unmodifiableSet(disabledWorlds);
        }
    }

    public record Blindness(boolean enabled, double distance) {
        public Blindness {
            distance = clampDouble(distance, 0.0, 128.0);
        }
    }

    public record LavaFog(boolean enabled, double distance) {
        public LavaFog {
            distance = clampDouble(distance, 0.0, 128.0);
        }
    }

    public record ThirdPerson(boolean enabled, double distance, double collisionOffset, boolean frontView) {
        public ThirdPerson {
            distance = clampDouble(distance, 0.0, 16.0);
            collisionOffset = clampDouble(collisionOffset, 0.0, 1.0);
        }
    }

    public record Prediction(boolean enabled, double leadTicks, double maxSpeed) {
        public Prediction {
            leadTicks = clampDouble(leadTicks, 0.0, 10.0);
            maxSpeed = clampDouble(maxSpeed, 0.0, 1000.0);
        }
    }

    public record Targets(TargetMode mode, Set<EntityType> includedTypes, Set<EntityType> excludedTypes,
                          TargetSpectatorPolicy spectators, InvisiblePolicy invisible, boolean glowingThroughWalls) {
        public Targets {
            includedTypes = includedTypes == null ? Set.of() : Collections.unmodifiableSet(includedTypes);
            excludedTypes = excludedTypes == null ? Set.of() : Collections.unmodifiableSet(excludedTypes);
        }
    }

    public record Players(boolean nametagGate, double nametagRadius,
                          PlayerThroughWalls throughWalls) {
        public Players {
            nametagRadius = clampDouble(nametagRadius, 16.0, 512.0);
        }
    }

    public record Mobs(boolean alwaysHideBelowSurface) {
    }

    public record Nametag(NametagPolicy behindWalls) {
    }

    public record Leaks(boolean entitySounds, boolean positionalSoundsNearHidden, double soundRadius,
                        boolean particlesNearHidden, double particleRadius, boolean locatorBarWaypoints,
                        boolean sanitizePassengers, boolean hidePassengersOfHiddenVehicles,
                        boolean blockBreakAnimation, boolean damageEventSources) {
        public Leaks {
            soundRadius = clampDouble(soundRadius, 0.0, 16.0);
            particleRadius = clampDouble(particleRadius, 0.0, 16.0);
        }
    }

    public record Surface(boolean keepVisible, int layers) {
        public Surface {
            layers = clampInt(layers, 0, 32);
        }
    }

    public record Cache(long sectionTtlTicks) {
        public Cache {
            sectionTtlTicks = clampInt((int) Math.min(Integer.MAX_VALUE, sectionTtlTicks), 0, 200_000);
        }
    }

    /**
     * Per-world override. Missing keys inherit the global value; an unknown world uses
     * {@link WorldOptions#DEFAULT}.
     */
    public record WorldOptions(boolean enabled, double maxDistance, PlayerThroughWalls throughWalls,
                               boolean mobsAlwaysHideBelowSurface, boolean nametagGate) {
        public static final WorldOptions DEFAULT = new WorldOptions(true, 128.0,
                PlayerThroughWalls.NAKED, true, true);

        public WorldOptions {
            maxDistance = clampDouble(maxDistance, 8.0, 512.0);
            throughWalls = throughWalls == null ? PlayerThroughWalls.NAKED : throughWalls;
        }
    }

    public record Access(String bypassPermission) {
        public Access {
            bypassPermission = bypassPermission == null || bypassPermission.isBlank() ? "antiesp.bypass" : bypassPermission;
        }
    }

    public record Diagnostics(boolean debugLog) {
    }

    public static AntiEspConfig load(FileConfiguration c) {
        Performance performance = new Performance(
                c.getInt("performance.check-interval-ticks", 2),
                c.getInt("performance.max-rays-per-tick", 4800),
                c.getInt("performance.max-reveals-per-second-per-observer", 40),
                c.getInt("performance.los-samples", Performance.DEFAULT_LOS_SAMPLES));
        Visibility visibility = new Visibility(
                c.getDouble("visibility.max-distance", 128.0),
                c.getDouble("visibility.min-distance", 0.5),
                c.getInt("visibility.hide-after-blocked-checks", 2),
                c.getInt("visibility.show-after-visible-checks", 1),
                lowerSet(c.getStringList("visibility.disabled-worlds")),
                enumOf(ObserverSpectatorPolicy.class, c.getString("visibility.observer-spectator", "HIDE"), ObserverSpectatorPolicy.HIDE),
                new Blindness(c.getBoolean("visibility.blindness.enabled", true), c.getDouble("visibility.blindness.distance", 5.0)),
                new LavaFog(c.getBoolean("visibility.lava-fog.enabled", true), c.getDouble("visibility.lava-fog.distance", 2.0)));
        ThirdPerson thirdPerson = new ThirdPerson(
                c.getBoolean("third-person.enabled", true),
                c.getDouble("third-person.distance", 4.0),
                c.getDouble("third-person.collision-offset", 0.1),
                c.getBoolean("third-person.front-view", true));
        Prediction prediction = new Prediction(
                c.getBoolean("prediction.enabled", true),
                c.getDouble("prediction.lead-ticks", 1.0),
                c.getDouble("prediction.max-speed", 80.0));
        Targets targets = new Targets(
                targetModeOf(c, "targets.mode", TargetMode.ALL),
                entityTypes(c.getStringList("targets.included-types")),
                entityTypes(c.getStringList("targets.excluded-types")),
                enumOf(TargetSpectatorPolicy.class, c.getString("targets.spectators", "HIDE"), TargetSpectatorPolicy.HIDE),
                enumOf(InvisiblePolicy.class, c.getString("targets.invisible-entities", "NORMAL"), InvisiblePolicy.NORMAL),
                c.getBoolean("targets.glowing-through-walls", true));
        Players players = new Players(
                c.getBoolean("players.nametag-gate", true),
                c.getDouble("players.nametag-radius", 64.0),
                enumOf(PlayerThroughWalls.class, c.getString("players.through-walls", "NAKED"),
                        PlayerThroughWalls.NAKED));
        Mobs mobs = new Mobs(c.getBoolean("mobs.always-hide-below-surface", false));
        Nametag nametag = new Nametag(enumOf(NametagPolicy.class,
                c.getString("nametag.behind-walls", "HIDE"), NametagPolicy.HIDE));
        Leaks leaks = new Leaks(
                c.getBoolean("leaks.entity-sounds", true),
                c.getBoolean("leaks.positional-sounds-near-hidden", true),
                c.getDouble("leaks.sound-radius", 2.0),
                c.getBoolean("leaks.particles-near-hidden", true),
                c.getDouble("leaks.particle-radius", 2.0),
                c.getBoolean("leaks.locator-bar-waypoints", true),
                c.getBoolean("leaks.sanitize-passengers", true),
                c.getBoolean("leaks.hide-passengers-of-hidden-vehicles", true),
                c.getBoolean("leaks.block-break-animation", true),
                c.getBoolean("leaks.damage-event-sources", true));
        Surface surface = new Surface(
                c.getBoolean("surface.keep-visible", true),
                c.getInt("surface.layers", 5));
        Cache cache = new Cache(c.getInt("cache.section-ttl-ticks", 0));
        Access access = new Access(c.getString("access.bypass-permission", "antiesp.bypass"));
        Map<String, WorldOptions> worlds = loadWorlds(c, players, mobs, visibility);
        Diagnostics diagnostics = new Diagnostics(c.getBoolean("diagnostics.debug-log", false));
        int configVersion = c.getInt("config-version", 2);
        return new AntiEspConfig(configVersion, c.getBoolean("enabled", true), performance, visibility, thirdPerson,
                prediction, targets, players, mobs, nametag, leaks, surface, cache, access, worlds, diagnostics);
    }

    private static Map<String, WorldOptions> loadWorlds(FileConfiguration c, Players players, Mobs mobs,
                                                         Visibility visibility) {
        ConfigurationSection section = c.getConfigurationSection("worlds");
        if (section == null) {
            return Map.of();
        }
        Map<String, WorldOptions> worlds = new HashMap<>();
        for (String name : section.getKeys(false)) {
            ConfigurationSection world = section.getConfigurationSection(name);
            String key = name.toLowerCase(Locale.ROOT);
            if (world == null) {
                boolean enabled = section.getBoolean(name, true);
                worlds.put(key, new WorldOptions(enabled, visibility.maxDistance(), players.throughWalls(),
                        mobs.alwaysHideBelowSurface(), players.nametagGate()));
                continue;
            }
            worlds.put(key, new WorldOptions(
                    world.getBoolean("enabled", true),
                    world.getDouble("max-distance", visibility.maxDistance()),
                    enumOf(PlayerThroughWalls.class, world.getString("through-walls", players.throughWalls().name()),
                            players.throughWalls()),
                    world.getBoolean("mobs-always-hide-below-surface", mobs.alwaysHideBelowSurface()),
                    world.getBoolean("nametag-gate", players.nametagGate())));
        }
        return Map.copyOf(worlds);
    }

    // ---- flat accessors keep the hot path free of nested-record navigation noise ----

    public int checkIntervalTicks() {
        return performance.checkIntervalTicks();
    }

    public int maxRaysPerTick() {
        return performance.maxRaysPerTick();
    }

    public int losSamples() {
        return performance.losSamples();
    }

    public int revealRateLimitPerSecond() {
        return performance.maxRevealsPerSecondPerObserver();
    }

    public double maxDistance() {
        return visibility.maxDistance();
    }

    public double minDistance() {
        return visibility.minDistance();
    }

    public int hideAfterChecks() {
        return visibility.hideAfterBlockedChecks();
    }

    public int showAfterChecks() {
        return visibility.showAfterVisibleChecks();
    }

    public ObserverSpectatorPolicy observerSpectator() {
        return visibility.observerSpectator();
    }

    public boolean blindnessEnabled() {
        return visibility.blindness().enabled();
    }

    public double blindnessDistance() {
        return visibility.blindness().distance();
    }

    public boolean lavaFogEnabled() {
        return visibility.lavaFog().enabled();
    }

    public double lavaFogDistance() {
        return visibility.lavaFog().distance();
    }

    public boolean f5Enabled() {
        return thirdPerson.enabled();
    }

    public double f5Distance() {
        return thirdPerson.distance();
    }

    public double f5CollisionOffset() {
        return thirdPerson.collisionOffset();
    }

    public boolean f5FrontView() {
        return thirdPerson.frontView();
    }

    public boolean predictEnabled() {
        return prediction.enabled();
    }

    public double predictLeadTicks() {
        return prediction.leadTicks();
    }

    public double predictMaxSpeed() {
        return prediction.maxSpeed();
    }

    public TargetMode targetMode() {
        return targets.mode();
    }

    public TargetSpectatorPolicy targetSpectator() {
        return targets.spectators();
    }

    public InvisiblePolicy invisiblePolicy() {
        return targets.invisible();
    }

    public boolean glowingThroughWalls() {
        return targets.glowingThroughWalls();
    }

    public boolean playerNametagGate() {
        return players.nametagGate();
    }

    public double playerNametagRadius() {
        return players.nametagRadius();
    }

    public PlayerThroughWalls playerThroughWalls() {
        return players.throughWalls();
    }

    public boolean mobsAlwaysHideBelowSurface() {
        return mobs.alwaysHideBelowSurface();
    }

    public boolean targetsOff() {
        return targets.mode() == TargetMode.OFF;
    }

    public NametagPolicy nametagPolicy() {
        return nametag.behindWalls();
    }

    public boolean hideEntitySounds() {
        return leaks.entitySounds();
    }

    public boolean hidePositionalSounds() {
        return leaks.positionalSoundsNearHidden();
    }

    public double soundRadius() {
        return leaks.soundRadius();
    }

    public boolean hideParticles() {
        return leaks.particlesNearHidden();
    }

    public double particleRadius() {
        return leaks.particleRadius();
    }

    public boolean hideWaypoints() {
        return leaks.locatorBarWaypoints();
    }

    public boolean sanitizePassengers() {
        return leaks.sanitizePassengers();
    }

    public boolean hidePassengersOfHidden() {
        return leaks.hidePassengersOfHiddenVehicles();
    }

    public boolean hideBlockBreakAnimation() {
        return leaks.blockBreakAnimation();
    }

    public boolean hideDamageSource() {
        return leaks.damageEventSources();
    }

    public boolean surfaceKeepVisible() {
        return surface.keepVisible();
    }

    public int surfaceLayers() {
        return surface.layers();
    }

    public long sectionTtlTicks() {
        return cache.sectionTtlTicks();
    }

    public String bypassPermission() {
        return access.bypassPermission();
    }

    public boolean debugLog() {
        return diagnostics.debugLog();
    }

    // The engine historically reads fields directly; records expose accessors with the same names
    // (enabled(), performance(), ...) so those call sites keep working unchanged.

    public WorldOptions worldOptions(String name) {
        if (name == null) {
            return new WorldOptions(true, visibility.maxDistance(), players.throughWalls(),
                    mobs.alwaysHideBelowSurface(), players.nametagGate());
        }
        WorldOptions override = worlds.get(name.toLowerCase(Locale.ROOT));
        if (override != null) {
            return override;
        }
        return new WorldOptions(!isNetherOrEnd(name), visibility.maxDistance(), players.throughWalls(),
                mobs.alwaysHideBelowSurface(), players.nametagGate());
    }

    /**
     * Built-in default for worlds without a {@code worlds:} override: protection is enabled in
     * the Overworld and disabled in Nether/End dimensions. A server owner can enable them
     * explicitly with {@code worlds.<name>.enabled: true}.
     */
    public static boolean isNetherOrEnd(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("world_nether") || n.equals("world_the_end")
                || n.endsWith("_nether") || n.endsWith("_the_end");
    }

    public double maxDistance(String worldName) {
        return worldOptions(worldName).maxDistance();
    }

    public PlayerThroughWalls playerThroughWalls(String worldName) {
        return worldOptions(worldName).throughWalls();
    }

    public boolean mobsAlwaysHideBelowSurface(String worldName) {
        return worldOptions(worldName).mobsAlwaysHideBelowSurface();
    }

    public boolean playerNametagGate(String worldName) {
        return worldOptions(worldName).nametagGate();
    }

    public boolean isWorldDisabled(String name) {
        if (name == null) return false;
        if (visibility.disabledWorlds().contains(name.toLowerCase(Locale.ROOT))) return true;
        WorldOptions override = worlds.get(name.toLowerCase(Locale.ROOT));
        if (override != null) {
            return !override.enabled();
        }
        return isNetherOrEnd(name);
    }

    public boolean isTypeManaged(EntityType type) {
        if (type == null) return false;
        // Loot drops and experience orbs are never entity-ESP secrets: hiding them
        // only makes killed-mob drops disappear for observers whose gate was
        // cancelled while the item was momentarily occluded. Keep them visible.
        if (type == EntityType.ITEM || type == EntityType.EXPERIENCE_ORB) {
            return false;
        }
        switch (targets.mode()) {
            case OFF -> {
                return false;
            }
            case PLAYERS_ONLY -> {
                if (type != EntityType.PLAYER) return false;
            }
            case MOBS_ONLY -> {
                if (type == EntityType.PLAYER) return false;
            }
            default -> {
            }
        }
        if (!targets.includedTypes().isEmpty() && !targets.includedTypes().contains(type)) return false;
        return !targets.excludedTypes().contains(type);
    }

    private static int clampInt(int value, int min, int max) {
        return value < min ? min : Math.min(value, max);
    }

    private static double clampDouble(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }

    private static Set<String> lowerSet(List<String> list) {
        Set<String> out = new LinkedHashSet<>();
        if (list != null) {
            for (String s : list) if (s != null) out.add(s.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static Set<EntityType> entityTypes(List<String> names) {
        if (names == null || names.isEmpty()) return Set.of();
        EnumSet<EntityType> set = EnumSet.noneOf(EntityType.class);
        for (String raw : names) {
            if (raw == null) continue;
            String normalized = raw.trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "").replace(' ', '_');
            try {
                set.add(EntityType.valueOf(normalized));
            } catch (IllegalArgumentException ignored) {
                // unknown type names are ignored rather than failing the whole configuration
            }
        }
        return set;
    }

    /**
     * YAML 1.1 parses the bare word {@code OFF} as boolean false. Accept that spelling so
     * {@code mode: OFF} works without quotes in config.yml.
     */
    private static TargetMode targetModeOf(FileConfiguration c, String path, TargetMode fallback) {
        Object raw = c.get(path);
        if (raw instanceof Boolean value) {
            return value ? fallback : TargetMode.OFF;
        }
        return enumOf(TargetMode.class, raw == null ? null : raw.toString(), fallback);
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String raw, E fallback) {
        if (raw == null) return fallback;
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}