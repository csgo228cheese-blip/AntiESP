package dev.serverdev.antiesp.bukkit;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockOcclusionModelTest {
    @Test
    void treeMaterialsAreNotSurfaceCandidates() {
        assertTrue(BlockOcclusionModel.isTree(Material.OAK_LEAVES));
        assertTrue(BlockOcclusionModel.isTree(Material.OAK_LOG));
        assertTrue(BlockOcclusionModel.isTree(Material.STRIPPED_OAK_WOOD));
        assertTrue(BlockOcclusionModel.isTree(Material.MANGROVE_ROOTS));
        assertFalse(BlockOcclusionModel.isTree(Material.STONE));
        assertFalse(BlockOcclusionModel.isTree(Material.GRASS_BLOCK));
        assertFalse(BlockOcclusionModel.isTree(Material.WATER));
    }
}