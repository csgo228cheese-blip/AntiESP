package dev.serverdev.antiesp.core;

import dev.serverdev.vision.core.occlusion.SectionMask;
import dev.serverdev.vision.core.occlusion.VoxelBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Mutable builder for {@link SectionMask}. Used on the main thread when a section is (re)built.
 */
public final class SectionMaskBuilder {
    private long[] bits;
    private final List<Partial> partials = new ArrayList<>(4);

    private static final class Partial {
        final int key;
        final VoxelBox[] boxes;

        Partial(int key, VoxelBox[] boxes) {
            this.key = key;
            this.boxes = boxes;
        }
    }

    public void addFull(int lx, int ly, int lz) {
        if (bits == null) bits = new long[64];
        int idx = SectionMask.index(lx, ly, lz);
        bits[idx >>> 6] |= 1L << (idx & 63);
    }

    public void addPartial(int lx, int ly, int lz, VoxelBox[] boxes) {
        if (boxes == null || boxes.length == 0) return;
        int idx = SectionMask.index(lx, ly, lz);
        // A block is either full or partial; if it was marked full, clear it.
        if (bits != null) bits[idx >>> 6] &= ~(1L << (idx & 63));
        partials.add(new Partial(idx, boxes));
    }

    public boolean isEmpty() {
        if (bits != null) {
            for (long l : bits) {
                if (l != 0L) return false;
            }
        }
        return partials.isEmpty();
    }

    public SectionMask build() {
        boolean anyFull = false;
        if (bits != null) {
            for (long l : bits) {
                if (l != 0L) {
                    anyFull = true;
                    break;
                }
            }
        }
        int n = partials.size();
        if (n == 0) {
            return anyFull ? new SectionMask(bits, null, null) : SectionMask.EMPTY;
        }
        partials.sort((a, b) -> Integer.compare(a.key, b.key));
        int[] keys = new int[n];
        VoxelBox[][] boxes = new VoxelBox[n][];
        int out = 0;
        for (int i = 0; i < n; i++) {
            Partial p = partials.get(i);
            if (out > 0 && keys[out - 1] == p.key) {
                boxes[out - 1] = p.boxes;
            } else {
                keys[out] = p.key;
                boxes[out] = p.boxes;
                out++;
            }
        }
        if (out != n) {
            int[] k2 = new int[out];
            VoxelBox[][] b2 = new VoxelBox[out][];
            System.arraycopy(keys, 0, k2, 0, out);
            System.arraycopy(boxes, 0, b2, 0, out);
            keys = k2;
            boxes = b2;
        }
        return new SectionMask(anyFull ? bits : null, keys, boxes);
    }
}
