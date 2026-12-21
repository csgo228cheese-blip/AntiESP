package dev.serverdev.antiesp.bukkit;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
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
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnExperienceOrb;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnLivingEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPainting;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPlayer;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWaypoint;
import dev.serverdev.antiesp.core.EntityGate;
import dev.serverdev.vision.anticore.entity.EntityInfoService;
import dev.serverdev.vision.core.entity.EntityInfoMode;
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
 * observer's client. Every synthetic packet goes through AntiCore's observed send path so AntiCheat
 * sees exactly what the client receives; filtering is applied before the packet is written.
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

    public static void sendDestroy(Player observer, int entityId, EntityInfoService info) {
        info.sendObserved(observer, new WrapperPlayServerDestroyEntities(entityId));
    }

    /**
     * Sends spawn + the client state of the entity to the observer. The mode is taken from the gate
     * (already switched before the transition) and applied to every synthetic packet.
     */
    public static void sendSpawnBundle(Player observer, Entity entity, EntityGate gate,
                                       int[] visiblePassengerIds,
                                       Entity vehicle, int[] passengerIdsOfVehicle,
                                       EntityInfoService info) {
        int id = entity.getEntityId();
        EntityInfoMode mode = VisibilityEngine.infoMode(gate, entity);
        Location loc = entity.getLocation();
        org.bukkit.util.Vector v = entity.getVelocity();
        Vector3d velocity = new Vector3d(v.getX(), v.getY(), v.getZ());
        sendSpawnPacket(observer, entity, gate, loc, velocity, mode, info);

        sendMetadata(observer, entity, id, mode, info);
        if (entity instanceof LivingEntity living) {
            sendEquipment(observer, living, id, mode, info);
            sendEffects(observer, living, id, mode, info);
            info.sendObserved(observer, new WrapperPlayServerEntityHeadLook(id, loc.getYaw()));
        }
        if (Math.abs(velocity.getX()) > 1e-3 || Math.abs(velocity.getY()) > 1e-3 || Math.abs(velocity.getZ()) > 1e-3) {
            info.sendObserved(observer, new WrapperPlayServerEntityVelocity(id, velocity));
        }
        if (visiblePassengerIds != null && visiblePassengerIds.length > 0) {
            info.sendObserved(observer, new WrapperPlayServerSetPassengers(id, visiblePassengerIds));
        }
        if (vehicle != null && passengerIdsOfVehicle != null && passengerIdsOfVehicle.length > 0) {
            info.sendObserved(observer, new WrapperPlayServerSetPassengers(vehicle.getEntityId(), passengerIdsOfVehicle));
        }
        if (entity instanceof LivingEntity le && le.isLeashed()) {
            Entity holder;
            try {
                holder = le.getLeashHolder();
            } catch (IllegalStateException raceWithUnleash) {
                holder = null;
            }
            if (holder != null) {
                info.sendObserved(observer, new WrapperPlayServerAttachEntity(id, holder.getEntityId(), true));
            }
        }
        // replay the last locator-bar waypoint for fully visible player targets only
        if (gate.mode() == dev.serverdev.antiesp.core.GateMode.VISIBLE
                && entity instanceof Player && gate.waypoint() instanceof TrackedWaypoint tw) {
            sendWaypoint(observer, gate.waypointOperation(), tw, info);
        }
    }

    private static void sendSpawnPacket(Player observer, Entity entity, EntityGate gate, Location loc,
                                        Vector3d velocity, EntityInfoMode mode, EntityInfoService info) {
        int id = entity.getEntityId();
        if (isModernSpawn()) {
            info.sendObserved(observer, new WrapperPlayServerSpawnEntity(
                    id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitEntityType(entity.getType()),
                    SpigotConversionUtil.fromBukkitLocation(loc),
                    loc.getYaw(), gate.spawnObjectData(), velocity));
            return;
        }
        // Legacy (<= 1.21.8) spawn packets carry metadata with the spawn.
        if (entity instanceof Player) {
            WrapperPlayServerSpawnPlayer wrapper = new WrapperPlayServerSpawnPlayer(id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitLocation(loc), SpigotConversionUtil.getEntityMetadata(entity));
            if (mode != EntityInfoMode.PASS) {
                info.rewriteSpawnMetadata(wrapper, mode, observer.getUniqueId(), id);
            }
            info.sendObserved(observer, wrapper);
        } else if (entity instanceof ExperienceOrb orb) {
            info.sendObserved(observer, new WrapperPlayServerSpawnExperienceOrb(id, loc.getX(), loc.getY(), loc.getZ(),
                    (short) orb.getExperience()));
        } else if (entity instanceof Painting painting) {
            info.sendObserved(observer, new WrapperPlayServerSpawnPainting(id, painting.getUniqueId(),
                    new com.github.retrooper.packetevents.util.Vector3i(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()),
                    com.github.retrooper.packetevents.protocol.world.Direction.valueOf(
                            switch (painting.getFacing()) {
                                case NORTH -> "NORTH";
                                case SOUTH -> "SOUTH";
                                case EAST -> "EAST";
                                default -> "WEST";
                            })));
        } else if (entity instanceof LivingEntity) {
            WrapperPlayServerSpawnLivingEntity wrapper = new WrapperPlayServerSpawnLivingEntity(id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitEntityType(entity.getType()),
                    SpigotConversionUtil.fromBukkitLocation(loc), loc.getYaw(), velocity,
                    SpigotConversionUtil.getEntityMetadata(entity));
            if (mode != EntityInfoMode.PASS) {
                info.rewriteSpawnMetadata(wrapper, mode, observer.getUniqueId(), id);
            }
            info.sendObserved(observer, wrapper);
        } else {
            info.sendObserved(observer, new WrapperPlayServerSpawnEntity(
                    id, entity.getUniqueId(),
                    SpigotConversionUtil.fromBukkitEntityType(entity.getType()),
                    SpigotConversionUtil.fromBukkitLocation(loc),
                    loc.getYaw(), gate.spawnObjectData(), velocity));
        }
    }

    /** Sends the full metadata; AntiCore applies the mode (spoof, strip or pass). */
    public static void sendMetadata(Player observer, Entity entity, int id, EntityInfoMode mode,
                                    EntityInfoService info) {
        WrapperPlayServerEntityMetadata wrapper = new WrapperPlayServerEntityMetadata(id,
                SpigotConversionUtil.getEntityMetadata(entity));
        if (mode != EntityInfoMode.PASS) {
            info.rewriteMetadata(wrapper, mode, observer.getUniqueId(), id);
        }
        info.sendObserved(observer, wrapper);
    }

    /** Sends full equipment; STRIPPED/HIDDEN targets have no equipment in the synthetic spawn. */
    public static void sendEquipment(Player observer, LivingEntity living, int id, EntityInfoMode mode,
                                     EntityInfoService info) {
        if (mode == EntityInfoMode.STRIPPED || mode == EntityInfoMode.HIDDEN) {
            return;
        }
        EntityEquipment eq = living.getEquipment();
        if (eq == null) {
            return;
        }
        List<Equipment> list = new ArrayList<>(6);
        addItem(list, EquipmentSlot.MAIN_HAND, eq.getItemInMainHand());
        addItem(list, EquipmentSlot.OFF_HAND, eq.getItemInOffHand());
        addItem(list, EquipmentSlot.BOOTS, eq.getBoots());
        addItem(list, EquipmentSlot.LEGGINGS, eq.getLeggings());
        addItem(list, EquipmentSlot.CHEST_PLATE, eq.getChestplate());
        addItem(list, EquipmentSlot.HELMET, eq.getHelmet());
        if (list.isEmpty()) {
            return;
        }
        WrapperPlayServerEntityEquipment wrapper = new WrapperPlayServerEntityEquipment(id, list);
        if (mode == EntityInfoMode.SPOOF) {
            info.rewriteEquipment(wrapper, mode, observer.getUniqueId(), id,
                    PacketEvents.getAPI().getPlayerManager().getClientVersion(observer));
        }
        info.sendObserved(observer, wrapper);
    }

    private static void addItem(List<Equipment> list, EquipmentSlot slot, org.bukkit.inventory.ItemStack item) {
        if (item != null && !item.getType().isAir()) {
            list.add(new Equipment(slot, SpigotConversionUtil.fromBukkitItemStack(item)));
        }
    }

    /** Sends full effects for visible targets; STRIPPED/HIDDEN targets receive none. */
    public static void sendEffects(Player observer, LivingEntity living, int id, EntityInfoMode mode,
                                   EntityInfoService info) {
        if (mode == EntityInfoMode.STRIPPED || mode == EntityInfoMode.HIDDEN) {
            return;
        }
        for (PotionEffect effect : living.getActivePotionEffects()) {
            PotionType type = SpigotConversionUtil.fromBukkitPotionEffectType(effect.getType());
            if (type == null) {
                continue;
            }
            byte flags = 0;
            if (effect.isAmbient()) flags |= 0x01;
            if (effect.hasParticles()) flags |= 0x02;
            if (effect.hasIcon()) flags |= 0x04;
            info.sendObserved(observer, new WrapperPlayServerEntityEffect(id, type, effect.getAmplifier(),
                    effect.getDuration(), flags));
        }
    }

    public static void sendWaypoint(Player observer, int operation, TrackedWaypoint waypoint,
                                    EntityInfoService info) {
        WrapperPlayServerWaypoint.Operation op = operation == 1
                ? WrapperPlayServerWaypoint.Operation.UNTRACK
                : (operation == 2 ? WrapperPlayServerWaypoint.Operation.UPDATE : WrapperPlayServerWaypoint.Operation.TRACK);
        sendWaypoint(observer, op, waypoint, info);
    }

    public static void sendWaypoint(Player observer, WrapperPlayServerWaypoint.Operation op,
                                    TrackedWaypoint waypoint, EntityInfoService info) {
        info.sendObserved(observer, new WrapperPlayServerWaypoint(op, waypoint));
    }
}