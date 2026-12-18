package dev.serverdev.antiesp.core;

import dev.serverdev.vision.core.occlusion.OcclusionSource;
import dev.serverdev.vision.core.occlusion.SectionMask;
import dev.serverdev.vision.core.occlusion.VoxelBox;

import java.util.HashMap;
import java.util.Map;

/** Test helpers: an in-memory occlusion world made of full blocks and boxes. */
public final class CoreTestSupport {
    private CoreTestSupport() {
    }

    public static final class TestWorld implements OcclusionSource {
        private final Map<Long, SectionMaskBuilder> builders = new HashMap<>();
        private final Map<Long, SectionMask> masks = new HashMap<>();

        private static long key(int sx, int sy, int sz) {
            return (((long) (sx & 0x3FFFFF)) << 42) | (((long) (sy & 0x3FFFFF)) << 21) | (sz & 0x3FFFFF);
        }

        private SectionMaskBuilder builder(int sx, int sy, int sz) {
            return builders.computeIfAbsent(key(sx, sy, sz), k -> new SectionMaskBuilder());
        }

        public TestWorld full(int x, int y, int z) {
            builder(x >> 4, y >> 4, z >> 4).addFull(x & 15, y & 15, z & 15);
            return this;
        }

        public TestWorld partial(int x, int y, int z, VoxelBox... boxes) {
            builder(x >> 4, y >> 4, z >> 4).addPartial(x & 15, y & 15, z & 15, boxes);
            return this;
        }

        public TestWorld wall(int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++)
                for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                    for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++)
                        full(x, y, z);
            return this;
        }

        public TestWorld build() {
            for (Map.Entry<Long, SectionMaskBuilder> e : builders.entrySet()) {
                masks.put(e.getKey(), e.getValue().build());
            }
            builders.clear();
            return this;
        }

        @Override
        public SectionMask section(int sx, int sy, int sz) {
            SectionMask m = masks.get(key(sx, sy, sz));
            return m == null ? SectionMask.EMPTY : m;
        }
    }
}
