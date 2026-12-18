package dev.serverdev.antiesp.core;

import dev.serverdev.vision.core.util.Int2ObjectMap;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Int2ObjectMapTest {
    @Test
    void randomizedAgainstHashMap() {
        Random rnd = new Random(42);
        Int2ObjectMap<Integer> map = new Int2ObjectMap<>(4);
        Map<Integer, Integer> ref = new HashMap<>();
        for (int i = 0; i < 20000; i++) {
            int key = rnd.nextInt(500);
            if (rnd.nextBoolean() || ref.isEmpty()) {
                int val = rnd.nextInt();
                map.put(key, val);
                ref.put(key, val);
            } else {
                Integer k = ref.keySet().iterator().next();
                key = k;
                assertEquals(ref.remove(key), map.remove(key));
                assertNull(map.get(key));
            }
            assertEquals(ref.size(), map.size());
            if (i % 97 == 0) {
                for (Map.Entry<Integer, Integer> e : ref.entrySet()) {
                    assertEquals(e.getValue(), map.get(e.getKey()));
                }
            }
        }
        for (Map.Entry<Integer, Integer> e : ref.entrySet()) {
            assertEquals(e.getValue(), map.get(e.getKey()));
        }
        map.clear();
        assertEquals(0, map.size());
    }
}
