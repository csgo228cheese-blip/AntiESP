package dev.serverdev.antiesp.command;

import dev.serverdev.antiesp.AntEspPlugin;
import dev.serverdev.antiesp.bukkit.BukkitOcclusionCache;
import dev.serverdev.antiesp.bukkit.ObserverSession;
import dev.serverdev.antiesp.bukkit.VisibilityEngine;
import dev.serverdev.antiesp.core.EntityGate;
import dev.serverdev.antiesp.core.GateMode;
import dev.serverdev.vision.core.occlusion.OcclusionSource;
import dev.serverdev.vision.core.occlusion.RayCaster;
import dev.serverdev.antiesp.text.Messages;
import dev.serverdev.vision.api.AntiEspApi;
import dev.serverdev.vision.api.WorldVisibilityService;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** /antiesp status|stats|reload|ray|bench|debug - parsing only; all text comes from messages.yml. */
public final class AntiEspCommand implements BasicCommand {
    private final AntEspPlugin plugin;
    private final VisibilityEngine engine;
    private final BukkitOcclusionCache cache;
    private final Messages messages;

    public AntiEspCommand(AntEspPlugin plugin, VisibilityEngine engine, BukkitOcclusionCache cache, Messages messages) {
        this.plugin = plugin;
        this.engine = engine;
        this.cache = cache;
        this.messages = messages;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> {
                if (allowed(sender, "antiesp.command.help")) messages.sendList(sender, "help");
            }
            case "status" -> {
                if (allowed(sender, "antiesp.command.status")) status(sender);
            }
            case "stats" -> {
                if (allowed(sender, "antiesp.command.stats")) stats(sender);
            }
            case "reload" -> {
                if (!allowed(sender, "antiesp.command.reload")) return;
                plugin.reloadEngine();
                messages.send(sender, "reload.done", messages.placeholders("engine", WorldVisibilityService.ENGINE_ID));
            }
            case "ray" -> {
                if (allowed(sender, "antiesp.command.ray")) ray(sender, args);
            }
            case "bench" -> {
                if (allowed(sender, "antiesp.command.bench")) bench(sender, args);
            }
            case "debug" -> {
                if (allowed(sender, "antiesp.command.debug")) debug(sender, args);
            }
            default -> messages.send(sender, "usage");
        }
    }

    private boolean allowed(CommandSender sender, String node) {
        if (sender.hasPermission(node)) return true;
        messages.send(sender, "no-permission");
        return false;
    }

    private void status(CommandSender sender) {
        var cfg = engine.config();
        messages.send(sender, "status.header");
        messages.send(sender, "status.settings", messages.placeholders(
                "enabled", String.valueOf(cfg.enabled()),
                "interval", String.valueOf(cfg.checkIntervalTicks()),
                "distance", String.valueOf(cfg.maxDistance()),
                "nametag", cfg.nametagPolicy().name(),
                "f5", String.valueOf(cfg.f5Enabled()),
                "prediction", String.valueOf(cfg.predictEnabled()),
                "targets", cfg.targetMode().name(),
                "surface", String.valueOf(cfg.surfaceKeepVisible()),
                "surface-layers", String.valueOf(cfg.surfaceLayers()),
                "players", cfg.playerNametagGate() ? cfg.playerNametagRadius() + "/" + cfg.playerSneakingRadius() : "off",
                "through-walls", cfg.playerThroughWalls().name(),
                "mobs-below", "LOS"));
        int gates = 0, hidden = 0, stripped = 0;
        for (ObserverSession s : engine.sessions()) {
            gates += s.gates.size();
            hidden += s.hiddenCount;
            stripped += Math.max(0, s.filteredCount - s.hiddenCount);
        }
        messages.send(sender, "status.counts", messages.placeholders(
                "observers", String.valueOf(engine.sessions().size()),
                "gates", String.valueOf(gates),
                "hidden", String.valueOf(hidden),
                "stripped", String.valueOf(stripped),
                "chunks", String.valueOf(cache.cachedChunks())));
        messages.send(sender, "status.diagnostics", messages.placeholders("diagnostics", engine.diagnostics()));
    }

    private void stats(CommandSender sender) {
        messages.send(sender, "stats.diagnostics", messages.placeholders("diagnostics", engine.diagnostics()));
        messages.send(sender, "stats.cache", messages.placeholders(
                "chunks", String.valueOf(cache.cachedChunks()),
                "builds", String.valueOf(cache.sectionBuilds()),
                "ttl", String.valueOf(cache.ttlRebuilds()),
                "evictions", String.valueOf(cache.chunkEvictions())));
    }

    private void ray(CommandSender sender, String[] args) {
        if (args.length != 7) {
            messages.send(sender, "ray.usage");
            return;
        }
        if (!(sender instanceof Player player)) {
            messages.send(sender, "ray.player-only");
            return;
        }
        try {
            double x0 = Double.parseDouble(args[1]), y0 = Double.parseDouble(args[2]), z0 = Double.parseDouble(args[3]);
            double x1 = Double.parseDouble(args[4]), y1 = Double.parseDouble(args[5]), z1 = Double.parseDouble(args[6]);
            long t0 = System.nanoTime();
            double t = cache.firstHit(player.getWorld(), x0, y0, z0, x1, y1, z1);
            long elapsed = System.nanoTime() - t0;
            messages.send(sender, "ray.result", messages.placeholders(
                    "hit", String.valueOf(t), "clear", String.valueOf(t < 0),
                    "time", elapsed + "ns", "chunks", String.valueOf(cache.cachedChunks())));
        } catch (NumberFormatException e) {
            messages.send(sender, "ray.invalid-number");
        }
    }

    private void bench(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "bench.player-only");
            return;
        }
        if (args.length > 1 && args[1].equalsIgnoreCase("build")) {
            benchSectionBuild(sender, player);
            return;
        }
        int rays = 20000;
        if (args.length > 1) {
            try {
                rays = Math.max(100, Math.min(2_000_000, Integer.parseInt(args[1])));
            } catch (NumberFormatException ignored) {
                // fall back to the default sample count; invalid input is not worth an error message
            }
        }
        OcclusionSource source = cache.source(player.getWorld());
        Location location = player.getLocation();
        Random random = new Random(42);
        int hits = 0;
        long totalNs = 0;
        long min = Long.MAX_VALUE, max = 0;
        for (int i = 0; i < Math.min(2000, rays / 4); i++) {
            double[] segment = randomSegment(location, random);
            RayCaster.trace(source, segment[0], segment[1], segment[2], segment[3], segment[4], segment[5]);
        }
        for (int i = 0; i < rays; i++) {
            double[] segment = randomSegment(location, random);
            long t0 = System.nanoTime();
            double t = RayCaster.trace(source, segment[0], segment[1], segment[2], segment[3], segment[4], segment[5]);
            long elapsed = System.nanoTime() - t0;
            totalNs += elapsed;
            if (elapsed < min) min = elapsed;
            if (elapsed > max) max = elapsed;
            if (t >= 0) hits++;
        }
        double avg = totalNs / (double) rays;
        messages.send(sender, "bench.result", messages.placeholders(
                "rays", String.valueOf(rays),
                "avg", String.format(Locale.ROOT, "%.1f", avg),
                "min", String.valueOf(min),
                "max", String.valueOf(max),
                "hitrate", String.format(Locale.ROOT, "%.1f", hits * 100.0 / rays)));
        messages.send(sender, "bench.builds", messages.placeholders(
                "builds", String.valueOf(cache.sectionBuilds()),
                "ttl", String.valueOf(cache.ttlRebuilds()),
                "chunks", String.valueOf(cache.cachedChunks())));
    }

    /** Times a cold rebuild of every section in the player's chunk (the worst-case cache miss cost). */
    private void benchSectionBuild(CommandSender sender, Player player) {
        var world = player.getWorld();
        int cx = player.getLocation().getBlockX() >> 4;
        int cz = player.getLocation().getBlockZ() >> 4;
        cache.invalidateChunk(world, cx, cz);
        OcclusionSource source = cache.source(world);
        int minSection = world.getMinHeight() >> 4;
        int maxSection = (world.getMaxHeight() - 1) >> 4;
        int sections = maxSection - minSection + 1;
        long t0 = System.nanoTime();
        for (int sy = minSection; sy <= maxSection; sy++) {
            source.section(cx, sy, cz);
        }
        long elapsed = System.nanoTime() - t0;
        // second pass is warm: only the section cache lookups
        long t1 = System.nanoTime();
        for (int sy = minSection; sy <= maxSection; sy++) {
            source.section(cx, sy, cz);
        }
        long warm = System.nanoTime() - t1;
        messages.send(sender, "bench.build.result", messages.placeholders(
                "chunk", cx + "," + cz,
                "sections", String.valueOf(sections),
                "total_ms", String.format(Locale.ROOT, "%.2f", elapsed / 1_000_000.0),
                "avg_us", String.format(Locale.ROOT, "%.1f", elapsed / 1000.0 / sections),
                "warm_us", String.format(Locale.ROOT, "%.1f", warm / 1000.0 / sections)));
    }

    private double[] randomSegment(Location location, Random random) {
        double x = location.getX() + (random.nextDouble() - 0.5) * 48;
        double y = location.getY() + (random.nextDouble() - 0.5) * 16;
        double z = location.getZ() + (random.nextDouble() - 0.5) * 48;
        double length = 8 + random.nextDouble() * 56;
        double yaw = random.nextDouble() * Math.PI * 2;
        double pitch = (random.nextDouble() - 0.5) * Math.PI;
        double dx = Math.cos(pitch) * Math.cos(yaw) * length;
        double dy = Math.sin(pitch) * length;
        double dz = Math.cos(pitch) * Math.sin(yaw) * length;
        return new double[]{x, y, z, x + dx, y + dy, z + dz};
    }

    private void debug(CommandSender sender, String[] args) {
        Player player;
        if (args.length > 1) {
            player = plugin.getServer().getPlayerExact(args[1]);
            if (player == null) {
                messages.send(sender, "debug.player-not-found", messages.placeholders("player", args[1]));
                return;
            }
        } else if (sender instanceof Player p) {
            player = p;
        } else {
            messages.send(sender, "debug.usage");
            return;
        }
        ObserverSession session = engine.getSession(player.getUniqueId());
        if (session == null) {
            messages.send(sender, "debug.no-session", messages.placeholders("player", player.getName()));
            return;
        }
        messages.send(sender, "debug.header", messages.placeholders(
                "passthrough", String.valueOf(session.passthrough),
                "gates", String.valueOf(session.gates.size()),
                "hidden", String.valueOf(session.hiddenCount),
                "filtered", String.valueOf(session.filteredCount),
                "rays", String.valueOf(session.raysSpent),
                "budget", String.valueOf(session.blockedByBudget)));
        int shown = 0;
        for (EntityGate gate : session.gates.values()) {
            if (!(gate.entity instanceof Entity entity)) continue;
            double distance = entity.getLocation().distance(player.getLocation());
            if (distance > 16) continue;
            String mode = switch (gate.mode()) {
                case GateMode.VISIBLE -> "VISIBLE";
                case GateMode.STRIPPED -> "STRIPPED";
                default -> "HIDDEN";
            };
            messages.send(sender, "debug.gate", messages.placeholders(
                    "type", entity.getType().name(),
                    "id", String.valueOf(gate.entityId),
                    "mode", mode,
                    "server", String.valueOf(gate.serverTracked()),
                    "client", String.valueOf(gate.clientTracked()),
                    "distance", String.format(Locale.ROOT, "%.1f", distance)));
            if (++shown >= 25) break;
        }
        int gates = 0;
        for (ObserverSession other : engine.sessions()) gates += other.gates.size();
        messages.send(sender, "debug.total-gates", messages.placeholders("gates", String.valueOf(gates)));
        messages.send(sender, "debug.states", messages.placeholders("states", java.util.Arrays.toString(AntiEspApi.TargetState.values())));
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String sub : List.of("help", "status", "stats", "reload", "ray", "bench", "debug")) {
                if (sub.startsWith(prefix) && source.getSender().hasPermission("antiesp.command." + sub)) {
                    out.add(sub);
                }
            }
            return out;
        }
        return List.of();
    }

    @Override
    public String permission() {
        return null;
    }
}


