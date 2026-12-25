package dev.serverdev.antiesp.bukkit;

import dev.serverdev.antiesp.config.AntiEspConfig;
import dev.serverdev.vision.core.occlusion.LineOfSightTester;
import dev.serverdev.vision.core.occlusion.OcclusionSource;

/** Lazily clip each camera at most once per observer scan, on the main thread. */
final class ObserverCameras {
    final double[] back = new double[3];
    final double[] front = new double[3];
    private int backState, frontState;

    void reset() {
        backState = frontState = 0;
    }

    boolean resolve(boolean forward, OcclusionSource source, ObserverSession s, AntiEspConfig cfg, boolean strict) {
        int state = forward ? frontState : backState;
        if (state != 0) return state > 0;
        double yaw = Math.toRadians(s.yaw), pitch = Math.toRadians(s.pitch);
        double sign = forward ? 1 : -1;
        double horizontal = sign * Math.cos(pitch);
        boolean valid = LineOfSightTester.clipCamera(source, s.x, s.eyeY, s.z,
                -Math.sin(yaw) * horizontal, -Math.sin(pitch) * sign, Math.cos(yaw) * horizontal,
                cfg.f5Distance(), cfg.f5CollisionOffset(), strict, forward ? front : back);
        if (forward) frontState = valid ? 1 : -1;
        else backState = valid ? 1 : -1;
        return valid;
    }
}
