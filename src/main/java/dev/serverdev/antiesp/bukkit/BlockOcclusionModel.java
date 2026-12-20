package dev.serverdev.antiesp.bukkit;

import dev.serverdev.vision.core.occlusion.VoxelBox;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.VoxelShape;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Visual occlusion model for blocks.
 *
 * <p>A block occludes a line of sight when it is visually opaque along the ray:
 * <ul>
 *   <li><b>See-through</b> blocks never occlude: air, non-solid blocks (plants, torches, signs, redstone,
 *       rails, snow layers? no - those are handled by shape), liquids, glass and panes, iron bars,
 *       leaves, fences, ice, slime/honey, portals, fire, spawner cages, grates, barriers/lights,
 *       scaffolding, powder snow, cobweb, chains/rods.</li>
 *   <li><b>Full occluders</b>: {@link Material#isOccluding()} blocks (opaque full cubes).</li>
 *   <li><b>Partial occluders</b>: any other solid block uses its real world-aware collision shape
 *       ({@link Block#getCollisionShape()}), which covers slabs, stairs, walls, closed fence gates and
 *       doors, trapdoors, chests, anvils, snow layers, pistons, cauldrons, beds, ...</li>
 * </ul>
 *
 * <p>Using the collision shape is intentionally slightly conservative for thin geometry (a fence or a
 * wall arm is thicker than its rendered model): the model prefers hiding an entity over leaking it.
 * Liquids are not occluders (you can see through water); lava fog is modelled separately on the observer.
 */
public final class BlockOcclusionModel {
    /** Returns true when the block is not an occluder. */
    public static final int KIND_NONE = 0;
    public static final int KIND_FULL = 1;
    public static final int KIND_PARTIAL = 2;

    /*
     * Do not scan Material.values() here. That initializes CraftLegacy and costs
     * 16-24 seconds on Paper 1.21.11/26.4.0. Only materials that actually occur
     * in loaded terrain are classified, and the result is cached per material.
     */
    private static final java.util.concurrent.ConcurrentHashMap<Material, Boolean> SEE_THROUGH =
            new java.util.concurrent.ConcurrentHashMap<>(256);

    private BlockOcclusionModel() {
    }

    /**
     * Triggers the one-time class initialization (including Paper's legacy
     * material mapping) during plugin startup instead of the first player's
     * visibility evaluation on the server thread.
     */
    public static void warmup() {
        quickClassify(Material.AIR);
    }

    private static boolean computeSeeThrough(Material m, String n) {
        if (m.isAir()) return true;
        if (!m.isSolid()) return true; // plants, torches, signs, banners, redstone, rails, fire, portals, liquids, ...
        if (n.contains("GLASS")) return true;
        if (n.endsWith("_PANE") || n.equals("IRON_BARS")) return true;
        if (n.endsWith("_FENCE")) return true; // fence gates end with _GATE and use their real shape
        if (n.contains("LEAVES")) return true;
        if (n.equals("WATER") || n.equals("LAVA") || n.equals("BUBBLE_COLUMN")) return true;
        if (n.contains("ICE")) return true;
        if (n.contains("SLIME") || n.contains("HONEY")) return true;
        if (n.contains("PORTAL") || n.equals("END_GATEWAY")) return true;
        if (n.equals("FIRE") || n.equals("SOUL_FIRE")) return true;
        if (n.equals("BARRIER") || n.equals("LIGHT") || n.equals("STRUCTURE_VOID") || n.equals("COBWEB")) return true;
        if (n.contains("SPAWNER") || n.contains("VAULT")) return true;
        if (n.endsWith("_GRATE")) return true;
        if (n.equals("SCAFFOLDING") || n.equals("POWDER_SNOW")) return true;
        if (n.equals("CHAIN") || n.equals("END_ROD") || n.equals("LIGHTNING_ROD")) return true;
        return false;
    }

    public static boolean isSeeThrough(Material material) {
        return SEE_THROUGH.computeIfAbsent(material, m -> computeSeeThrough(m, m.name()));
    }

    /**
     * Tree parts (leaves, logs, wood, giant mushrooms, ...) do not define the
     * terrain surface of a column. Paper has no "is this block part of a tree"
     * API, so the material tags/names are the reliable classifier.
     */
    public static boolean isTree(Material material) {
        return IS_TREE.computeIfAbsent(material, m -> {
            String n = m.name();
            return n.contains("LEAVES")
                    || n.endsWith("_LOG")
                    || n.endsWith("_WOOD")
                    || n.contains("MUSHROOM_BLOCK")
                    || n.contains("MUSHROOM_STEM")
                    || n.contains("MANGROVE_ROOTS")
                    || n.equals("BAMBOO_BLOCK")
                    || n.endsWith("_SAPLING")
                    || n.contains("AZALEA");
        });
    }

    private static final java.util.concurrent.ConcurrentHashMap<Material, Boolean> IS_TREE =
            new java.util.concurrent.ConcurrentHashMap<>(64);

    /**
     * Classifies a block using only its material: returns KIND_NONE or KIND_FULL, or -1 when the real
     * shape must be consulted (solid, not see-through, not a full occluder).
     */
    public static int quickClassify(Material material) {
        if (isSeeThrough(material)) return KIND_NONE;
        if (material.isOccluding()) return KIND_FULL;
        return -1;
    }

    /**
     * Resolves the shape of a block whose quick classification returned -1.
     * Returns null for none, {@link #FULL_BOXES} marker via {@link ShapeResult#full} or partial boxes.
     */
    public static final class ShapeResult {
        public boolean none;
        public boolean full;
        public VoxelBox[] boxes;
    }

    private static final ThreadLocal<ShapeResult> SCRATCH = ThreadLocal.withInitial(ShapeResult::new);

    public static ShapeResult shapeOf(Block block, ShapeResult out) {
        out.none = true;
        out.full = false;
        out.boxes = null;
        VoxelShape shape;
        try {
            shape = block.getCollisionShape();
        } catch (Throwable t) {
            // Fallback: never fail open on a solid block
            if (block.getType().isOccluding()) {
                out.none = false;
                out.full = true;
                return out;
            }
            return out;
        }
        if (shape == null) return out;
        Collection<BoundingBox> boxes = shape.getBoundingBoxes();
        if (boxes.isEmpty()) return out;
        if (boxes.size() == 1) {
            BoundingBox b = boxes.iterator().next();
            if (b.getMinX() <= 1e-7 && b.getMinY() <= 1e-7 && b.getMinZ() <= 1e-7
                    && b.getMaxX() >= 1 - 1e-7 && b.getMaxY() >= 1 - 1e-7 && b.getMaxZ() >= 1 - 1e-7) {
                out.none = false;
                out.full = true;
                return out;
            }
        }
        List<VoxelBox> list = new ArrayList<>(boxes.size());
        for (BoundingBox b : boxes) {
            double minX = clamp(b.getMinX()), minY = clamp(b.getMinY()), minZ = clamp(b.getMinZ());
            double maxX = clamp(b.getMaxX()), maxY = clamp(b.getMaxY()), maxZ = clamp(b.getMaxZ());
            if ((maxX - minX) < 1e-4 || (maxY - minY) < 1e-4 || (maxZ - minZ) < 1e-4) continue;
            list.add(new VoxelBox(minX, minY, minZ, maxX, maxY, maxZ));
        }
        if (list.isEmpty()) return out;
        out.none = false;
        out.boxes = list.toArray(new VoxelBox[0]);
        return out;
    }

    private static double clamp(double v) {
        if (v < 0) return 0;
        if (v > 1) return 1;
        return v;
    }

    public static ShapeResult scratch() {
        return SCRATCH.get();
    }
}

