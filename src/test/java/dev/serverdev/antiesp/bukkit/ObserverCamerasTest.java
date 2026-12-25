package dev.serverdev.antiesp.bukkit;

import dev.serverdev.antiesp.config.AntiEspConfig;
import dev.serverdev.vision.core.occlusion.OcclusionSource;
import dev.serverdev.vision.core.occlusion.SectionMask;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ObserverCamerasTest {
    @Test
    void cachesBothViewsSeparatelyAndReclipsAfterReset() {
        var cfg = AntiEspConfig.load(new YamlConfiguration());
        var observer = new ObserverSession(UUID.randomUUID(), null);
        var cameras = observer.cameras;
        int[] reads = {0};
        OcclusionSource source = (x, y, z) -> {
            reads[0]++;
            return SectionMask.EMPTY;
        };
        assertTrue(cameras.resolve(false, source, observer, cfg, true));
        int once = reads[0];
        assertTrue(once > 0);
        assertTrue(cameras.resolve(false, source, observer, cfg, true));
        assertEquals(once, reads[0]);
        assertTrue(cameras.resolve(true, source, observer, cfg, true));
        assertTrue(cameras.back[2] < 0 && cameras.front[2] > 0);
        observer.yaw = 90;
        cameras.reset();
        assertTrue(cameras.resolve(false, source, observer, cfg, true));
        assertTrue(cameras.back[0] > 0);
    }
}
