package dev.serverdev.antiesp.bukkit;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import dev.serverdev.antiesp.AntEspPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.event.server.RemoteServerCommandEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.potion.PotionEffectType;

/**
 * Bukkit event bridge. Every handler runs on the main thread and only feeds the engine's dirty
 * bookkeeping; no visibility decisions are made here.
 */
public final class BukkitListeners implements Listener {
    private final AntEspPlugin plugin;
    private final VisibilityEngine engine;
    private final BukkitOcclusionCache cache;

    public BukkitListeners(AntEspPlugin plugin, VisibilityEngine engine, BukkitOcclusionCache cache) {
        this.plugin = plugin;
        this.engine = engine;
        this.cache = cache;
    }

    // ------------------------------------------------------------------ players

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLogin(PlayerLoginEvent event) {
        engine.createSession(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        engine.createSession(event.getPlayer());
        engine.onJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        engine.removeSession(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        engine.onObserverContextChanged(player);
        engine.onEntityAdded(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        engine.onObserverContextChanged(player);
        engine.onEntityAdded(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (event.getTo() == null) return;
        if (event.getFrom().getWorld() != event.getTo().getWorld()) {
            engine.onObserverContextChanged(player);
            engine.onEntityAdded(player);
        } else {
            engine.markObserverDirty(player);
            engine.markTargetDirty(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        engine.markObserverDirty(player);
        engine.markTargetDirty(player);
        if (event.getNewGameMode() == GameMode.SPECTATOR) {
            engine.onObserverContextChanged(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSneak(PlayerToggleSneakEvent event) {
        engine.markTargetDirty(event.getPlayer());
        engine.markObserverDirty(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSprint(PlayerToggleSprintEvent event) {
        engine.markTargetDirty(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPotion(EntityPotionEffectEvent event) {
        PotionEffectType type = event.getModifiedType();
        if (type == null) return;
        if (type.equals(PotionEffectType.GLOWING) || type.equals(PotionEffectType.INVISIBILITY)
                || type.equals(PotionEffectType.BLINDNESS)) {
            engine.markTargetDirty(event.getEntity());
            if (event.getEntity() instanceof Player p) engine.markObserverDirty(p);
        }
    }

    // ------------------------------------------------------------------ entity lifecycle

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityAdded(EntityAddToWorldEvent event) {
        engine.onEntityAdded(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityRemove(EntityRemoveEvent event) {
        engine.onEntityRemoved(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityRemoveFromWorld(EntityRemoveFromWorldEvent event) {
        engine.onEntityRemoved(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityTeleport(EntityTeleportEvent event) {
        Entity entity = event.getEntity();
        if (event.getFrom().getWorld() != event.getTo().getWorld()) {
            engine.onEntityRemoved(entity);
            engine.onEntityAdded(entity);
        } else {
            engine.markTargetDirty(entity);
        }
    }

    // ------------------------------------------------------------------ block changes

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockFade(BlockFadeEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockGrow(BlockGrowEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        changed(event.getBlock());
        changed(event.getToBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFluidLevel(FluidLevelChangeEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        for (Block b : event.blockList()) changed(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        for (Block b : event.blockList()) changed(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        changed(event.getBlock());
        for (Block b : event.getBlocks()) changed(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        changed(event.getBlock());
        for (Block b : event.getBlocks()) changed(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        for (BlockState state : event.getBlocks()) {
            Block b = state.getBlock();
            engine.onBlockChanged(b.getWorld(), b.getX(), b.getY(), b.getZ());
        }
    }

    private void changed(Block block) {
        engine.onBlockChanged(block.getWorld(), block.getX(), block.getY(), block.getZ());
    }

    // ------------------------------------------------------------------ worlds / chunks / commands

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        cache.onChunkUnload(event.getWorld(), event.getChunk().getX(), event.getChunk().getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldUnload(WorldUnloadEvent event) {
        cache.onWorldUnload(event.getWorld());
    }

    /**
     * Player-issued /setblock, /fill, /clone and /place invalidate the cache immediately.
     * Console/RCON/command-block edits fire no Bukkit event; they are covered by the section TTL
     * (config cache.section-ttl-ticks) and by explicit {@link WorldVisibilityService#invalidateBlock}
     * calls from other plugins.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage();
        if (msg == null || msg.length() < 2) return;
        String raw = msg.substring(1);
        org.bukkit.World world = event.getPlayer().getWorld();
        org.bukkit.Location origin = event.getPlayer().getLocation();
        plugin.getServer().getGlobalRegionScheduler().execute(plugin,
                () -> plugin.handleWorldCommand(raw, world, origin));
    }

    /**
     * Console and RCON edits fire no BlockPlace/Break event. Paper exposes
     * ServerCommandEvent / RemoteServerCommandEvent for them, so the cache is
     * invalidated immediately even with section-ttl-ticks: 0.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerCommand(ServerCommandEvent event) {
        handleConsoleCommand(event.getCommand());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemoteServerCommand(RemoteServerCommandEvent event) {
        handleConsoleCommand(event.getCommand());
    }

    private void handleConsoleCommand(String raw) {
        // parsed below
        if (raw == null || raw.isBlank()) return;
        if (Bukkit.getWorlds().isEmpty()) return;
        // ServerCommandEvent/RemoteServerCommandEvent fire before the command is
        // executed. Invalidate on the next region tick so the cache rebuild sees
        // the post-command world state.
        org.bukkit.World override = Bukkit.getWorld("world");
        final org.bukkit.World world = override != null ? override : Bukkit.getWorlds().get(0);
        plugin.getServer().getGlobalRegionScheduler().execute(plugin,
                () -> plugin.handleWorldCommand(raw, world, null));
    }
}
