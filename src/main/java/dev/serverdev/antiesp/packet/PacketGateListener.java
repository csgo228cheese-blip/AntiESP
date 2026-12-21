package dev.serverdev.antiesp.packet;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.waypoint.TrackedWaypoint;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDamageEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntitySoundEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerFacePlayer;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerParticle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWaypoint;
import dev.serverdev.antiesp.bukkit.HiddenBox;
import dev.serverdev.antiesp.bukkit.ObserverSession;
import dev.serverdev.antiesp.bukkit.VisibilityEngine;
import dev.serverdev.antiesp.config.AntiEspConfig;
import dev.serverdev.antiesp.core.EntityGate;
import dev.serverdev.antiesp.core.GateMode;
import dev.serverdev.vision.anticore.packet.PacketGuard;
import dev.serverdev.vision.core.entity.EntityInfoMode;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.netty.buffer.ByteBuf;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Netty-side packet gate. Runs on the PacketEvents outgoing-packet thread and only touches concurrent
 * engine state; no Bukkit world/entity access happens here. Information hiding and decoy values are
 * delegated to AntiCore's {@link dev.serverdev.vision.anticore.entity.EntityInfoService}.
 *
 * <p>Registered at LOWEST so AntiCheat's outgoing listeners (LOW) see the final packet state.</p>
 */
public final class PacketGateListener extends PacketListenerAbstract {
    private static final int K_SPAWN = 1;
    private static final int K_DESTROY = 2;
    private static final int K_ENTITY = 3;
    private static final int K_METADATA = 4;
    private static final int K_EQUIPMENT = 5;
    private static final int K_EFFECT = 6;
    private static final int K_STATUS = 7;
    private static final int K_PASSENGERS = 8;
    private static final int K_ATTACH = 9;
    private static final int K_COLLECT = 10;
    private static final int K_DAMAGE = 11;
    private static final int K_ENTITY_SOUND = 12;
    private static final int K_WAYPOINT = 13;
    private static final int K_PARTICLE = 14;
    private static final int K_SOUND_EFFECT = 15;
    private static final int K_FACE_PLAYER = 16;
    private static final int K_ATTRIBUTES = 17;
    private static final int K_FIRST_VARINT_ANIMATION = 101;

    private final VisibilityEngine engine;
    private final Map<PacketTypeCommon, Integer> kinds = new IdentityHashMap<>(48);

    public PacketGateListener(VisibilityEngine engine) {
        super(PacketListenerPriority.LOWEST);
        this.engine = engine;
        register();
    }

    private void register() {
        kinds.put(PacketType.Play.Server.SPAWN_ENTITY, K_SPAWN);
        kinds.put(PacketType.Play.Server.SPAWN_LIVING_ENTITY, K_SPAWN);
        kinds.put(PacketType.Play.Server.SPAWN_PLAYER, K_SPAWN);
        kinds.put(PacketType.Play.Server.SPAWN_EXPERIENCE_ORB, K_SPAWN);
        kinds.put(PacketType.Play.Server.SPAWN_PAINTING, K_SPAWN);
        kinds.put(PacketType.Play.Server.SPAWN_WEATHER_ENTITY, K_SPAWN);
        kinds.put(PacketType.Play.Server.DESTROY_ENTITIES, K_DESTROY);

        kinds.put(PacketType.Play.Server.ENTITY_RELATIVE_MOVE, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_ROTATION, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_TELEPORT, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_POSITION_SYNC, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_VELOCITY, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_HEAD_LOOK, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_ANIMATION, K_ENTITY);
        kinds.put(PacketType.Play.Server.HURT_ANIMATION, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_MOVEMENT, K_ENTITY);
        kinds.put(PacketType.Play.Server.MOVE_MINECART, K_ENTITY);
        kinds.put(PacketType.Play.Server.ADD_ENTITY_MOTION, K_ENTITY);
        kinds.put(PacketType.Play.Server.ENTITY_METADATA, K_METADATA);
        kinds.put(PacketType.Play.Server.ENTITY_EQUIPMENT, K_EQUIPMENT);
        kinds.put(PacketType.Play.Server.ENTITY_EFFECT, K_EFFECT);
        kinds.put(PacketType.Play.Server.REMOVE_ENTITY_EFFECT, K_EFFECT);
        kinds.put(PacketType.Play.Server.ENTITY_STATUS, K_STATUS);
        kinds.put(PacketType.Play.Server.SET_PASSENGERS, K_PASSENGERS);
        kinds.put(PacketType.Play.Server.ATTACH_ENTITY, K_ATTACH);
        kinds.put(PacketType.Play.Server.COLLECT_ITEM, K_COLLECT);
        kinds.put(PacketType.Play.Server.DAMAGE_EVENT, K_DAMAGE);
        kinds.put(PacketType.Play.Server.ENTITY_SOUND_EFFECT, K_ENTITY_SOUND);
        kinds.put(PacketType.Play.Server.WAYPOINT, K_WAYPOINT);
        kinds.put(PacketType.Play.Server.PARTICLE, K_PARTICLE);
        kinds.put(PacketType.Play.Server.SOUND_EFFECT, K_SOUND_EFFECT);
        kinds.put(PacketType.Play.Server.FACE_PLAYER, K_FACE_PLAYER);
        kinds.put(PacketType.Play.Server.UPDATE_ATTRIBUTES, K_ATTRIBUTES);
        kinds.put(PacketType.Play.Server.BLOCK_BREAK_ANIMATION, K_FIRST_VARINT_ANIMATION);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (PacketGuard.SELF_SEND.get()) {
            return;
        }
        VisibilityEngine engine = this.engine;
        AntiEspConfig cfg = engine.config();
        if (!cfg.enabled()) return;
        var user = event.getUser();
        if (user == null) return;
        UUID uuid = user.getUUID();
        if (uuid == null) return;
        ObserverSession s = engine.getSession(uuid);
        if (s == null || s.passthrough) return;
        Integer kindObj = kinds.get(event.getPacketType());
        if (kindObj == null) return;
        int kind = kindObj;
        ByteBuf buf = (ByteBuf) event.getByteBuf();
        if (buf == null) return;
        int ri = buf.readerIndex();
        int readable = buf.readableBytes();
        if (readable < 1) return;
        try {
            switch (kind) {
                case K_SPAWN -> handleSpawn(event, s, kind, buf, ri, user.getClientVersion(), cfg);
                case K_DESTROY -> handleDestroy(s, buf, ri);
                case K_ENTITY -> handleFirstVarint(event, s, kind, buf, ri);
                case K_METADATA -> handleMetadata(event, s, buf, ri);
                case K_EQUIPMENT -> handleEquipment(event, s, buf, ri);
                case K_ATTRIBUTES -> handleAttributes(event, s, buf, ri);
                case K_EFFECT -> handleFirstVarint(event, s, kind, buf, ri);
                case K_STATUS -> handleStatus(event, s, buf, ri);
                case K_PASSENGERS -> handlePassengers(event, s, buf, ri, cfg);
                case K_ATTACH -> handleAttach(event, s, buf, ri);
                case K_COLLECT -> handleCollect(event, s, buf, ri);
                case K_DAMAGE -> handleDamage(event, s, cfg);
                case K_ENTITY_SOUND -> handleEntitySound(event, s, cfg);
                case K_WAYPOINT -> handleWaypoint(event, s, cfg);
                case K_PARTICLE -> handleParticle(event, s, cfg);
                case K_SOUND_EFFECT -> handleSoundEffect(event, s, cfg);
                case K_FACE_PLAYER -> handleFacePlayer(event, s);
                case K_FIRST_VARINT_ANIMATION -> handleBlockBreakAnimation(event, s, buf, ri);
                default -> {
                }
            }
        } catch (IndexOutOfBoundsException ignored) {
            // malformed / unexpected layout: never break the packet stream; leave the packet untouched
            engine.debugPacket("packet layout failed type=" + event.getPacketType());
        }
    }

    // ------------------------------------------------------------------ handlers

    private void handleSpawn(PacketSendEvent event, ObserverSession s, int kind, ByteBuf buf, int ri,
                             ClientVersion version, AntiEspConfig cfg) {
        int id = readVarInt(buf, ri);
        if (id < 0) return;
        int p = ri + varIntSize(id);
        UUID entityUuid = null;
        org.bukkit.entity.EntityType bukkitType = null;
        int objectData = 0;
        PacketTypeCommon type = event.getPacketType();
        if (type == PacketType.Play.Server.SPAWN_ENTITY) {
            if (p + 16 > buf.writerIndex()) return;
            entityUuid = readUuid(buf, p);
            p += 16;
            int typeId = readVarInt(buf, p);
            p += varIntSize(typeId);
            bukkitType = resolveBukkitType(version, typeId, s);
            // x,y,z (24) + velocity (6) + pitch,yaw,headPitch (3)
            int dataOffset = p + 24 + 6 + 3;
            if (dataOffset < buf.writerIndex()) {
                objectData = readVarInt(buf, dataOffset);
            }
        } else if (type == PacketType.Play.Server.SPAWN_PLAYER) {
            if (p + 16 <= buf.writerIndex()) entityUuid = readUuid(buf, p);
            bukkitType = org.bukkit.entity.EntityType.PLAYER;
        } else if (type == PacketType.Play.Server.SPAWN_EXPERIENCE_ORB) {
            bukkitType = org.bukkit.entity.EntityType.EXPERIENCE_ORB;
        } else if (type == PacketType.Play.Server.SPAWN_PAINTING) {
            if (p + 16 <= buf.writerIndex()) entityUuid = readUuid(buf, p);
            bukkitType = org.bukkit.entity.EntityType.PAINTING;
        } else if (type == PacketType.Play.Server.SPAWN_WEATHER_ENTITY) {
            bukkitType = org.bukkit.entity.EntityType.LIGHTNING_BOLT;
        } else if (type == PacketType.Play.Server.SPAWN_LIVING_ENTITY) {
            if (p + 16 <= buf.writerIndex()) entityUuid = readUuid(buf, p);
            p += 16;
            if (p < buf.writerIndex()) {
                int typeId = readVarInt(buf, p);
                bukkitType = resolveBukkitType(version, typeId, s);
            }
        }
        if (bukkitType != null && !cfg.isTypeManaged(bukkitType)) {
            return; // not managed: pass through untouched
        }
        EntityGate gate = s.gates.get(id);
        if (gate == null) {
            EntityGate fresh = new EntityGate(id, entityUuid, GateMode.HIDDEN);
            fresh.setPlayerTarget(bukkitType == org.bukkit.entity.EntityType.PLAYER);
            EntityGate prev = s.gates.putIfAbsent(id, fresh);
            gate = prev != null ? prev : fresh;
            if (prev == null && entityUuid != null && bukkitType == org.bukkit.entity.EntityType.PLAYER) {
                s.playerGates.putIfAbsent(entityUuid, gate);
            }
        }
        gate.recordSpawnObjectData(objectData);
        if (!gate.onServerSpawn()) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
            s.unknownSpawns.add(id);
            return;
        }
        if (engine.info().filter(event, infoMode(gate), s.uuid, id) && event.isCancelled()) {
            engine.addPacketsDropped(1);
        }
    }

    private void handleDestroy(ObserverSession s, ByteBuf buf, int ri) {
        int count = readVarInt(buf, ri);
        if (count < 0 || count > 4096) return;
        int p = ri + varIntSize(count);
        for (int i = 0; i < count; i++) {
            int id = readVarInt(buf, p);
            p += varIntSize(id);
            EntityGate gate = s.gates.get(id);
            if (gate != null) {
                gate.onServerDestroy();
                engine.debugPacket("server destroy obs=" + s.uuid + " id=" + id);
            }
        }
        // destroy packets always pass: the client ignores unknown ids
    }

    private void handleFirstVarint(PacketSendEvent event, ObserverSession s, int kind, ByteBuf buf, int ri) {
        int id = readVarInt(buf, ri);
        EntityGate gate = s.gates.get(id);
        if (gate == null) return;
        if (gate.mode() == GateMode.HIDDEN) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
            return;
        }
        if (kind == K_EFFECT && gate.mode() != GateMode.VISIBLE) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
            return;
        }
        if (kind == K_ENTITY && gate.mode() == GateMode.STRIPPED
                && event.getPacketType() == PacketType.Play.Server.HURT_ANIMATION) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private void handleMetadata(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        int id = readVarInt(buf, ri);
        EntityGate gate = s.gates.get(id);
        if (gate == null) return;
        engine.info().filter(event, infoMode(gate), s.uuid, id);
        if (event.isCancelled()) {
            engine.addPacketsDropped(1);
        }
    }

    private void handleEquipment(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        int id = readVarInt(buf, ri);
        EntityGate gate = s.gates.get(id);
        if (gate == null) return;
        engine.info().filter(event, infoMode(gate), s.uuid, id);
        if (event.isCancelled()) {
            engine.addPacketsDropped(1);
        }
    }

    private void handleAttributes(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        int id = readVarInt(buf, ri);
        EntityGate gate = s.gates.get(id);
        if (gate == null) return;
        engine.info().filter(event, infoMode(gate), s.uuid, id);
        if (event.isCancelled()) {
            engine.addPacketsDropped(1);
        }
    }

    private void handleStatus(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        if (ri + 4 > buf.writerIndex()) return;
        int id = buf.getInt(ri);
        EntityGate gate = s.gates.get(id);
        if (gate == null) return;
        engine.info().filter(event, infoMode(gate), s.uuid, id);
        if (event.isCancelled()) {
            engine.addPacketsDropped(1);
        }
    }

    private void handlePassengers(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri, AntiEspConfig cfg) {
        int vehicleId = readVarInt(buf, ri);
        int p = ri + varIntSize(vehicleId);
        int count = readVarInt(buf, p);
        p += varIntSize(count);
        if (count < 0 || count > 256) return;
        int[] passengers = new int[count];
        for (int i = 0; i < count; i++) {
            int pid = readVarInt(buf, p);
            p += varIntSize(pid);
            passengers[i] = pid;
        }
        EntityGate vehicleGate = s.gates.get(vehicleId);
        if (vehicleGate != null && vehicleGate.mode() == GateMode.HIDDEN) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
            return;
        }
        if (!cfg.sanitizePassengers()) return;
        int[] filtered = null;
        for (int i = 0; i < passengers.length; i++) {
            EntityGate g = s.gates.get(passengers[i]);
            if (g != null && g.mode() == GateMode.HIDDEN) {
                if (filtered == null) {
                    filtered = new int[passengers.length];
                    System.arraycopy(passengers, 0, filtered, 0, passengers.length);
                }
                filtered[i] = -1;
            }
        }
        if (filtered == null) return;
        int n = 0;
        for (int v : filtered) if (v >= 0) n++;
        int[] out = new int[n];
        n = 0;
        for (int v : filtered) if (v >= 0) out[n++] = v;
        WrapperPlayServerSetPassengers wrapper = new WrapperPlayServerSetPassengers(event);
        wrapper.setPassengers(out);
        engine.debugPacket("set_passengers filtered vehicle=" + vehicleId + " in=" + java.util.Arrays.toString(passengers)
                + " out=" + java.util.Arrays.toString(out));
    }

    private void handleAttach(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        if (ri + 8 > buf.writerIndex()) return;
        int attached = buf.getInt(ri);
        int holding = buf.getInt(ri + 4);
        EntityGate a = s.gates.get(attached);
        EntityGate h = s.gates.get(holding);
        if ((a != null && a.mode() == GateMode.HIDDEN) || (h != null && h.mode() == GateMode.HIDDEN)) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private void handleCollect(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        int collected = readVarInt(buf, ri);
        int p = ri + varIntSize(collected);
        int collector = readVarInt(buf, p);
        EntityGate a = s.gates.get(collected);
        EntityGate b = s.gates.get(collector);
        if ((a != null && a.mode() == GateMode.HIDDEN) || (b != null && b.mode() == GateMode.HIDDEN)) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private void handleDamage(PacketSendEvent event, ObserverSession s, AntiEspConfig cfg) {
        if (s.filteredCount == 0) return;
        WrapperPlayServerDamageEvent wrapper = new WrapperPlayServerDamageEvent(event);
        int id = wrapper.getEntityId();
        EntityGate gate = s.gates.get(id);
        if (gate != null && gate.mode() != GateMode.VISIBLE) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
            return;
        }
        if (cfg.hideDamageSource()) {
            EntityGate cause = s.gates.get(wrapper.getSourceCauseId());
            if (cause != null && cause.mode() == GateMode.HIDDEN) {
                event.setCancelled(true);
                engine.addPacketsDropped(1);
                return;
            }
            EntityGate direct = s.gates.get(wrapper.getSourceDirectId());
            if (direct != null && direct.mode() == GateMode.HIDDEN) {
                event.setCancelled(true);
                engine.addPacketsDropped(1);
            }
        }
    }

    private void handleEntitySound(PacketSendEvent event, ObserverSession s, AntiEspConfig cfg) {
        WrapperPlayServerEntitySoundEffect wrapper = new WrapperPlayServerEntitySoundEffect(event);
        EntityGate gate = s.gates.get(wrapper.getEntityId());
        if (gate == null) return;
        if (gate.mode() == GateMode.VISIBLE) return;
        if (cfg.hideEntitySounds() || gate.mode() == GateMode.HIDDEN) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private void handleWaypoint(PacketSendEvent event, ObserverSession s, AntiEspConfig cfg) {
        if (!cfg.hideWaypoints() || s.playerGates.isEmpty()) return;
        WrapperPlayServerWaypoint wrapper = new WrapperPlayServerWaypoint(event);
        TrackedWaypoint waypoint = wrapper.getWaypoint();
        if (waypoint == null) return;
        var identifier = waypoint.getIdentifier();
        if (identifier == null || identifier.isRight()) return;
        UUID id = identifier.getLeft();
        EntityGate gate = s.playerGates.get(id);
        if (gate == null) return;
        WrapperPlayServerWaypoint.Operation op = wrapper.getOperation();
        if (op == WrapperPlayServerWaypoint.Operation.TRACK || op == WrapperPlayServerWaypoint.Operation.UPDATE) {
            gate.setWaypoint(waypoint, op == WrapperPlayServerWaypoint.Operation.UPDATE ? 2 : 0);
        }
        if (gate.mode() == GateMode.HIDDEN || gate.mode() == GateMode.STRIPPED) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private void handleParticle(PacketSendEvent event, ObserverSession s, AntiEspConfig cfg) {
        if (!cfg.hideParticles() || s.hiddenCount == 0) return;
        WrapperPlayServerParticle wrapper = new WrapperPlayServerParticle(event);
        Vector3d pos = wrapper.getPosition();
        if (pos == null) return;
        for (HiddenBox box : s.hiddenBoxes) {
            if (box.containsExpanded(pos.getX(), pos.getY(), pos.getZ(), cfg.particleRadius())) {
                event.setCancelled(true);
                engine.addPacketsDropped(1);
                return;
            }
        }
    }

    private void handleSoundEffect(PacketSendEvent event, ObserverSession s, AntiEspConfig cfg) {
        if (!cfg.hidePositionalSounds() || s.hiddenCount == 0) return;
        WrapperPlayServerSoundEffect wrapper = new WrapperPlayServerSoundEffect(event);
        var pos = wrapper.getEffectPosition();
        if (pos == null) return;
        double x = pos.getX() / 8.0, y = pos.getY() / 8.0, z = pos.getZ() / 8.0;
        for (HiddenBox box : s.hiddenBoxes) {
            if (box.containsExpanded(x, y, z, cfg.soundRadius())) {
                event.setCancelled(true);
                engine.addPacketsDropped(1);
                return;
            }
        }
    }

    private void handleFacePlayer(PacketSendEvent event, ObserverSession s) {
        if (s.filteredCount == 0) return;
        WrapperPlayServerFacePlayer wrapper = new WrapperPlayServerFacePlayer(event);
        var target = wrapper.getTargetEntity();
        if (target == null) return;
        EntityGate gate = s.gates.get(target.getEntityId());
        if (gate != null && gate.mode() == GateMode.HIDDEN) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private void handleBlockBreakAnimation(PacketSendEvent event, ObserverSession s, ByteBuf buf, int ri) {
        AntiEspConfig cfg = engine.config();
        if (!cfg.hideBlockBreakAnimation()) return;
        int id = readVarInt(buf, ri);
        EntityGate gate = s.gates.get(id);
        if (gate != null && gate.mode() != GateMode.VISIBLE) {
            event.setCancelled(true);
            engine.addPacketsDropped(1);
        }
    }

    private static EntityInfoMode infoMode(EntityGate gate) {
        int mode = gate.mode();
        if (mode == GateMode.HIDDEN) {
            return EntityInfoMode.HIDDEN;
        }
        if (mode == GateMode.STRIPPED) {
            return EntityInfoMode.STRIPPED;
        }
        return gate.playerTarget() ? EntityInfoMode.SPOOF : EntityInfoMode.PASS;
    }

    // ------------------------------------------------------------------ raw helpers

    private org.bukkit.entity.EntityType resolveBukkitType(ClientVersion version, int typeId, ObserverSession s) {
        try {
            EntityType peType = EntityTypes.getById(version, typeId);
            return peType == null ? null : SpigotConversionUtil.toBukkitEntityType(peType);
        } catch (RuntimeException unknownType) {
            engine.debugPacket("unknown entity type id=" + typeId + " observer=" + s.uuid);
            return null;
        }
    }

    private static int readVarInt(ByteBuf buf, int index) {
        int result = 0;
        int shift = 0;
        int i = index;
        while (true) {
            byte b = buf.getByte(i++);
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
            if (shift > 35) throw new IndexOutOfBoundsException("varint too long");
        }
        return result;
    }

    private static int varIntSize(int value) {
        int size = 1;
        while ((value & ~0x7F) != 0) {
            value >>>= 7;
            size++;
        }
        return size;
    }

    private static UUID readUuid(ByteBuf buf, int index) {
        return new UUID(buf.getLong(index), buf.getLong(index + 8));
    }
}