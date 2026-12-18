package dev.serverdev.antiesp.bukkit;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.protocol.potion.PotionType;
import com.github.retrooper.packetevents.protocol.world.waypoint.TrackedWaypoint;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerAttachEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRemoveEntityEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnExperienceOrb;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnLivingEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPainting;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPlayer;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWaypoint;
import dev.serverdev.antiesp.core.EntityGate;
import dev.serverdev.antiesp.core.GateMode;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Painting;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;

/**
 * Main-thread construction of the packets needed to (re)introduce a server-tracked entity to one
 * observer's client, and to switch between full and nametag-stripped states. All methods must be
 * called on the server main thread.
 */
public final class EntityResync {
    private EntityResync() {
    }

    public static boolean isModernSpawn() {
        try {
            return PacketEvents.getAPI().getServerManager().getVersion().isNewerThanOrEquals(ServerVersion.V_1_21_9);
        } catch (Throwable t) {
            return true;
        }
    }

    public static void sendDestroy(Player observer, int entityId) {
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer, new WrapperPlayServerDestroyEntities(entityId));
    }

    /**
     * Sends spawn + full client state of the entity to the observer.
     *
     * @param visiblePassengerIds passengers of the entity that the observer's client currently knows
     * @param vehicle             the vehicle the entity is riding, or null; if the vehicle is visible
     *                            its passenger list is re-sent after the spawn so the client mounts it
     * @param passengerIdsOfVehicle visible passengers of that vehicle
     */
    public static void sendSpawnBundle(Player observer, Entity entity, EntityGate gate,
                                       int[] visiblePassengerIds,
                                       Entity vehicle, int[] passengerIdsOfVehicle) {
        int id = entity.getEntityId();
        Location loc = entity.getLocation();
        org.bukkit.util.Vector v = entity.getVelocity();
        Vector3d velocity = new Vector3d(v.getX(), v.getY(), v.getZ());
        sendSpawnPacket(observer, entity, gate, loc, velocity);

        // A hidden -> stripped transition (vanilla nametag policy or a player seen "naked"
        // through a wall) must not leak the real equipment, effects or unsafe metadata.
        boolean stripped = gate.mode() == GateMode.STRIPPED;
        sendMetadata(observer, entity, id, stripped);
        if (entity instanceof LivingEntity living) {
            sendEquipment(observer, living, id, stripped);
            sendEffects(observer, living, id, stripped);
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer, new WrapperPlayServerEntityHeadLook(id, loc.getYaw()));
        }
        if (Math.abs(velocity.getX()) > 1e-3 || Math.abs(velocity.getY()) > 1e-3 || Math.abs(velocity.getZ()) > 1e-3) {
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer, new WrapperPlayServerEntityVelocity(id, velocity));
        }
        if (visiblePassengerIds != null && visiblePassengerIds.length > 0) {
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer, new WrapperPlayServerSetPassengers(id, visiblePassengerIds));
        }
        if (vehicle != null && passengerIdsOfVehicle != null && passengerIdsOfVehicle.length > 0) {
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer,
                    new WrapperPlayServerSetPassengers(vehicle.getEntityId(), passengerIdsOfVehicle));
        }
        if (entity instanceof LivingEntity le && le.isLeashed()) {
            Entity holder;
            try {
                holder = le.getLeashHolder();
            } catch (IllegalStateException raceWithUnleash) {
                holder = null;
            }
            if (holder != null) {
                PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer,
                        new WrapperPlayServerAttachEntity(id, holder.getEntityId(), true));
            }
        }
        // replay the last locator-bar waypoint for fully visible player targets only
        // (waypoints are suppressed while hidden or stripped/naked)
        if (gate.mode() == GateMode.VISIBLE && entity instanceof Player && gate.waypoint() instanceof TrackedWaypoint tw) {
            sendWaypoint(observer, gate.waypointOperation(), tw);
        }
    }

    private static void sendSpawnPacket(Player observer, Entity entity, EntityGate gate, Location loc, Vector3d velocity) {
        int id = entity.getEntityId();
        var playerManager = PacketEvents.getAPI().getPlayerManager();
        if (isModernSpawn()) {
            playerManager.sendPacketSilently(observer, new WrapperPlayServerSpawnEntity(
                    id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitEntityType(entity.getType()),
                    SpigotConversionUtil.fromBukkitLocation(loc),
                    loc.getYaw(), gate.spawnObjectData(), velocity));
            return;
        }
        // Legacy (<= 1.21.8) spawn packets
        if (entity instanceof Player) {
            List<EntityData<?>> meta = SpigotConversionUtil.getEntityMetadata(entity);
            playerManager.sendPacketSilently(observer, new WrapperPlayServerSpawnPlayer(id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitLocation(loc), meta));
        } else if (entity instanceof ExperienceOrb orb) {
            playerManager.sendPacketSilently(observer, new WrapperPlayServerSpawnExperienceOrb(id, loc.getX(), loc.getY(), loc.getZ(), (short) orb.getExperience()));
        } else if (entity instanceof Painting painting) {
            playerManager.sendPacketSilently(observer, new WrapperPlayServerSpawnPainting(id, painting.getUniqueId(),
                    new com.github.retrooper.packetevents.util.Vector3i(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()),
                    com.github.retrooper.packetevents.protocol.world.Direction.valueOf(
                            switch (painting.getFacing()) {
                                case NORTH -> "NORTH";
                                case SOUTH -> "SOUTH";
                                case EAST -> "EAST";
                                default -> "WEST";
                            })));
        } else if (entity instanceof LivingEntity) {
            List<EntityData<?>> meta = SpigotConversionUtil.getEntityMetadata(entity);
            playerManager.sendPacketSilently(observer, new WrapperPlayServerSpawnLivingEntity(id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitEntityType(entity.getType()),
                    SpigotConversionUtil.fromBukkitLocation(loc), loc.getYaw(), velocity, meta));
        } else {
            playerManager.sendPacketSilently(observer, new WrapperPlayServerSpawnEntity(
                    id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitEntityType(entity.getType()),
                    SpigotConversionUtil.fromBukkitLocation(loc),
                    loc.getYaw(), gate.spawnObjectData(), velocity));
        }
    }

    /** Sends metadata; when {@code stripped} only nametag-safe indexes (flags, custom name, pose) are kept. */
    public static void sendMetadata(Player observer, Entity entity, int id, boolean stripped) {
        List<EntityData<?>> meta = SpigotConversionUtil.getEntityMetadata(entity);
        if (stripped) {
            meta = filterSafeMetadata(meta);
        }
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer, new WrapperPlayServerEntityMetadata(id, meta));
    }

    /** Keeps only metadata indexes needed for vanilla nametag rendering (flags, custom name, pose). */
    public static List<EntityData<?>> filterSafeMetadata(List<EntityData<?>> in) {
        List<EntityData<?>> out = new ArrayList<>(Math.min(4, in.size()));
        for (EntityData<?> d : in) {
            switch (d.getIndex()) {
                case 0: // entity flags: on fire, sneaking, invisible, glowing ...
                case 2: // custom name
                case 3: // custom name visible
                case 6: // pose (player)
                    out.add(d);
                    break;
                default:
                    break;
            }
        }
        return out;
    }

    public static void sendEquipment(Player observer, LivingEntity living, int id, boolean stripped) {
        var playerManager = PacketEvents.getAPI().getPlayerManager();
        if (stripped) {
            List<Equipment> empty = new ArrayList<>(6);
            empty.add(new Equipment(EquipmentSlot.MAIN_HAND, ItemStack.EMPTY));
            empty.add(new Equipment(EquipmentSlot.OFF_HAND, ItemStack.EMPTY));
            empty.add(new Equipment(EquipmentSlot.BOOTS, ItemStack.EMPTY));
            empty.add(new Equipment(EquipmentSlot.LEGGINGS, ItemStack.EMPTY));
            empty.add(new Equipment(EquipmentSlot.CHEST_PLATE, ItemStack.EMPTY));
            empty.add(new Equipment(EquipmentSlot.HELMET, ItemStack.EMPTY));
            playerManager.sendPacketSilently(observer, new WrapperPlayServerEntityEquipment(id, empty));
            return;
        }
        EntityEquipment eq = living.getEquipment();
        if (eq == null) return;
        List<Equipment> list = new ArrayList<>(6);
        addItem(list, EquipmentSlot.MAIN_HAND, eq.getItemInMainHand());
        addItem(list, EquipmentSlot.OFF_HAND, eq.getItemInOffHand());
        addItem(list, EquipmentSlot.BOOTS, eq.getBoots());
        addItem(list, EquipmentSlot.LEGGINGS, eq.getLeggings());
        addItem(list, EquipmentSlot.CHEST_PLATE, eq.getChestplate());
        addItem(list, EquipmentSlot.HELMET, eq.getHelmet());
        if (!list.isEmpty()) {
            playerManager.sendPacketSilently(observer, new WrapperPlayServerEntityEquipment(id, list));
        }
    }

    private static void addItem(List<Equipment> list, EquipmentSlot slot, org.bukkit.inventory.ItemStack item) {
        if (item != null && !item.getType().isAir()) {
            list.add(new Equipment(slot, SpigotConversionUtil.fromBukkitItemStack(item)));
        }
    }

    public static void sendEffects(Player observer, LivingEntity living, int id, boolean stripped) {
        var playerManager = PacketEvents.getAPI().getPlayerManager();
        if (stripped) {
            for (PotionEffect effect : living.getActivePotionEffects()) {
                PotionType type = SpigotConversionUtil.fromBukkitPotionEffectType(effect.getType());
                if (type != null) {
                    playerManager.sendPacketSilently(observer, new WrapperPlayServerRemoveEntityEffect(id, type));
                }
            }
            return;
        }
        for (PotionEffect effect : living.getActivePotionEffects()) {
            PotionType type = SpigotConversionUtil.fromBukkitPotionEffectType(effect.getType());
            if (type == null) continue;
            byte flags = 0;
            if (effect.isAmbient()) flags |= 0x01;
            if (effect.hasParticles()) flags |= 0x02;
            if (effect.hasIcon()) flags |= 0x04;
            playerManager.sendPacketSilently(observer, new WrapperPlayServerEntityEffect(id, type, effect.getAmplifier(), effect.getDuration(), flags));
        }
    }

    public static void sendWaypoint(Player observer, int operation, TrackedWaypoint waypoint) {
        WrapperPlayServerWaypoint.Operation op = operation == 1 ? WrapperPlayServerWaypoint.Operation.UNTRACK
                : (operation == 2 ? WrapperPlayServerWaypoint.Operation.UPDATE : WrapperPlayServerWaypoint.Operation.TRACK);
        sendWaypoint(observer, op, waypoint);
    }

    public static void sendWaypoint(Player observer, WrapperPlayServerWaypoint.Operation op, TrackedWaypoint waypoint) {
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently(observer, new WrapperPlayServerWaypoint(op, waypoint));
    }
}

