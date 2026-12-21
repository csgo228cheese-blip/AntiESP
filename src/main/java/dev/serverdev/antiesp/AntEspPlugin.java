package dev.serverdev.antiesp;

import com.github.retrooper.packetevents.PacketEvents;
import dev.serverdev.antiesp.bukkit.BukkitListeners;
import dev.serverdev.antiesp.bukkit.BukkitOcclusionCache;
import dev.serverdev.antiesp.bukkit.VisibilityEngine;
import dev.serverdev.antiesp.command.AntiEspCommand;
import dev.serverdev.antiesp.config.AntiEspConfig;
import dev.serverdev.antiesp.packet.PacketGateListener;
import dev.serverdev.vision.anticore.api.AntiCoreApi;
import dev.serverdev.vision.api.AntiEspApi;
import dev.serverdev.vision.api.WorldVisibilityService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;
import java.util.logging.Level;

/**
 * AntiESP - packet-level, ray-traced entity visibility for Paper 1.21.11.
 *
 * <p>One module of a three-plugin visibility stack: AntiESP owns entities, AntiFreecam owns terrain
 * masking and Orebfuscator owns ores. The shared block occlusion engine is published as a Bukkit
 * service ({@link WorldVisibilityService}) so the other modules can share it.
 */
public final class AntEspPlugin extends JavaPlugin {
    private AntiEspConfig config;
    private BukkitOcclusionCache cache;
    private VisibilityEngine engine;
    private PacketGateListener packetListener;
    private BukkitTask tickTask;

    @Override
    public void onEnable() {
        long start = System.nanoTime();
        if (Bukkit.getPluginManager().getPlugin("PacketEvents") == null) {
            getLogger().severe("PacketEvents is required but not installed. Disabling AntiESP.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        config = AntiEspConfig.load(getConfig());
        long warmStart = System.nanoTime();
        dev.serverdev.antiesp.bukkit.BlockOcclusionModel.warmup();
        getLogger().info("AntiESP occlusion model warmed up in "
                + ((System.nanoTime() - warmStart) / 1_000_000) + " ms");
        AntiCoreApi core = Bukkit.getServicesManager().load(AntiCoreApi.class);
        if (core == null) {
            getLogger().severe("AntiCore API is not available; disabling AntiESP.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        cache = new BukkitOcclusionCache(config.sectionTtlTicks());
        engine = new VisibilityEngine(this, cache, config, core.entityInfo(), core::strictRaycast);
        cache.setTickSource(engine::currentTick);

        Bukkit.getPluginManager().registerEvents(new BukkitListeners(this, engine, cache), this);

        packetListener = new PacketGateListener(engine);
        try {
            PacketEvents.getAPI().getEventManager().registerListener(packetListener);
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "Failed to register PacketEvents listener; disabling AntiESP", t);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        // one lightweight task per tick: velocity sampling + budgeted evaluation every N ticks
        tickTask = Bukkit.getScheduler().runTaskTimer(this, engine::onTick, 1L, 1L);

        Bukkit.getServicesManager().register(WorldVisibilityService.class, cache, this, ServicePriority.Normal);
        Bukkit.getServicesManager().register(AntiEspApi.class, engine, this, ServicePriority.Normal);

        AntiEspCommand command = new AntiEspCommand(this, engine, cache, new dev.serverdev.antiesp.text.Messages(this));
        getLifecycleManager().registerEventHandler(
                io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS,
                event -> event.registrar().register("antiesp", java.util.List.of("aesp"), command));

        // existing online players (plugin reload/enable): build sessions and gates
        for (var p : Bukkit.getOnlinePlayers()) {
            engine.createSession(p);
            engine.onJoin(p);
        }

        getLogger().info("AntiESP enabled in " + ((System.nanoTime() - start) / 1_000_000) + " ms"
                + " (interval=" + config.checkIntervalTicks() + "t, max-distance=" + config.maxDistance()
                + ", nametag-policy=" + config.nametagPolicy() + ", engine=" + WorldVisibilityService.ENGINE_ID + ")");
        dev.serverdev.vision.anticore.diag.UpdateChecker.check(this, "csgo228cheese-blip/AntiESP");
    }

    @Override
    public void onDisable() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (packetListener != null) {
            try {
                PacketEvents.getAPI().getEventManager().unregisterListener(packetListener);
            } catch (RuntimeException e) {
                getLogger().warning("AntiESP: failed to unregister PacketEvents listener: " + e.getMessage());
            }
            packetListener = null;
        }
        if (engine != null) {
            engine.shutdown();
        }
        if (cache != null) {
            cache.clear();
        }
        try {
            Bukkit.getServicesManager().unregisterAll(this);
        } catch (RuntimeException e) {
            getLogger().warning("AntiESP: failed to unregister services: " + e.getMessage());
        }
        engine = null;
        cache = null;
        getLogger().info("AntiESP disabled");
    }

    public AntiEspConfig config() {
        return config;
    }

    public VisibilityEngine engine() {
        return engine;
    }

    public BukkitOcclusionCache cache() {
        return cache;
    }

    /** Reloads config.yml and re-evaluates every observer. */
    public void reloadEngine() {
        reloadConfig();
        AntiEspConfig cfg = AntiEspConfig.load(getConfig());
        this.config = cfg;
        if (engine != null) {
            engine.reload(cfg);
        }
        if (cache != null) {
            cache.setTtlTicks(cfg.sectionTtlTicks());
        }
    }

    /**
     * Intercepts world-editing commands (console, RCON, command blocks, players) because Bukkit has no
     * generic block-change event for them. Parses the common vanilla commands and invalidates the
     * affected cache regions so hidden entities are revealed/hidden immediately.
     */
    public void handleWorldCommand(String raw, World fallbackWorld, Location origin) {
        if (raw == null) return;
        String s = raw.trim();
        if (s.startsWith("/")) s = s.substring(1);
        if (s.isEmpty()) return;
        String[] tok = s.split("\\s+");
        if (tok.length == 0) return;
        String label = tok[0].toLowerCase(Locale.ROOT);
        if (label.contains(":")) label = label.substring(label.indexOf(':') + 1);
        try {
            switch (label) {
                case "setblock" -> {
                    if (tok.length < 4) return;
                    double x = coord(tok[1], origin, 0), y = coord(tok[2], origin, 1), z = coord(tok[3], origin, 2);
                    engine.onRegionChanged(fallbackWorld, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z),
                            (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
                }
                case "fill" -> {
                    if (tok.length < 7) return;
                    double x1 = coord(tok[1], origin, 0), y1 = coord(tok[2], origin, 1), z1 = coord(tok[3], origin, 2);
                    double x2 = coord(tok[4], origin, 0), y2 = coord(tok[5], origin, 1), z2 = coord(tok[6], origin, 2);
                    int minX = (int) Math.floor(Math.min(x1, x2)), maxX = (int) Math.floor(Math.max(x1, x2));
                    int minY = (int) Math.floor(Math.min(y1, y2)), maxY = (int) Math.floor(Math.max(y1, y2));
                    int minZ = (int) Math.floor(Math.min(z1, z2)), maxZ = (int) Math.floor(Math.max(z1, z2));
                    engine.onRegionChanged(fallbackWorld, minX, minY, minZ, maxX, maxY, maxZ);
                }
                case "clone" -> {
                    if (tok.length < 7) return;
                    double x1 = coord(tok[1], origin, 0), y1 = coord(tok[2], origin, 1), z1 = coord(tok[3], origin, 2);
                    double x2 = coord(tok[4], origin, 0), y2 = coord(tok[5], origin, 1), z2 = coord(tok[6], origin, 2);
                    double dx = tok.length > 7 ? coord(tok[7], origin, 0) : x1;
                    double dy = tok.length > 8 ? coord(tok[8], origin, 1) : y1;
                    double dz = tok.length > 9 ? coord(tok[9], origin, 2) : z1;
                    int sx = (int) Math.floor(x1), sy = (int) Math.floor(y1), sz = (int) Math.floor(z1);
                    int ex = (int) Math.floor(x2), ey = (int) Math.floor(y2), ez = (int) Math.floor(z2);
                    int tx = (int) Math.floor(dx), ty = (int) Math.floor(dy), tz = (int) Math.floor(dz);
                    int minX = Math.min(sx, ex), maxX = Math.max(sx, ex);
                    int minY = Math.min(sy, ey), maxY = Math.max(sy, ey);
                    int minZ = Math.min(sz, ez), maxZ = Math.max(sz, ez);
                    // invalidate both source and destination regions
                    engine.onRegionChanged(fallbackWorld, minX, minY, minZ, maxX, maxY, maxZ);
                    engine.onRegionChanged(fallbackWorld, tx, ty, tz, tx + (maxX - minX), ty + (maxY - minY), tz + (maxZ - minZ));
                }
                case "place" -> {
                    if (tok.length < 5) return;
                    double x = coord(tok[2], origin, 0), y = coord(tok[3], origin, 1), z = coord(tok[4], origin, 2);
                    engine.onRegionChanged(fallbackWorld, (int) Math.floor(x) - 16, (int) Math.floor(y) - 8,
                            (int) Math.floor(z) - 16, (int) Math.floor(x) + 16, (int) Math.floor(y) + 40,
                            (int) Math.floor(z) + 16);
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            if (config != null && config.debugLog()) {
                getLogger().log(Level.WARNING, "AntiESP: could not parse world command '" + raw + "'", t);
            }
        }
        if (config != null && config.debugLog()) {
            getLogger().info("[debug] world command handled: " + label + " -> " + raw);
        }
    }

    private static double coord(String token, Location origin, int axis) {
        if (token != null && token.startsWith("~")) {
            double base = origin == null ? 0 : (axis == 0 ? origin.getX() : axis == 1 ? origin.getY() : origin.getZ());
            if (token.length() == 1) return base;
            return base + Double.parseDouble(token.substring(1));
        }
        if (token != null && token.startsWith("^")) {
            return 0; // local coordinates are rare and only player-relative; skip precise handling
        }
        return Double.parseDouble(token);
    }
}
