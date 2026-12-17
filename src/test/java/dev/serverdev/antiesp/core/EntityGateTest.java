package dev.serverdev.antiesp.core;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EntityGateTest {
    private static EntityGate gate(int mode) {
        return new EntityGate(42, UUID.randomUUID(), mode);
    }

    @Test
    void hiddenGateDropsSpawnAndRegistersServerTracking() {
        EntityGate g = gate(GateMode.HIDDEN);
        assertFalse(g.onServerSpawn());
        assertTrue(g.serverTracked());
        assertFalse(g.clientTracked());
        // reveal sends a bundle
        assertEquals(EntityGate.TRANSITION_SEND_SPAWN_BUNDLE, g.beginTransition(GateMode.VISIBLE));
        assertEquals(GateMode.VISIBLE, g.mode());
        assertTrue(g.clientTracked());
    }

    @Test
    void visibleGatePassesSpawnThenHideSendsDestroy() {
        EntityGate g = gate(GateMode.VISIBLE);
        assertTrue(g.onServerSpawn());
        assertTrue(g.clientTracked());
        assertEquals(EntityGate.TRANSITION_SEND_DESTROY, g.beginTransition(GateMode.HIDDEN));
        assertFalse(g.clientTracked());
        assertEquals(GateMode.HIDDEN, g.mode());
        // second hide is a no-op
        assertEquals(EntityGate.TRANSITION_NONE, g.beginTransition(GateMode.HIDDEN));
    }

    @Test
    void revealBeforeServerSpawnNeverSendsSyntheticPacket() {
        EntityGate g = gate(GateMode.HIDDEN);
        // server has not sent spawn yet
        assertEquals(EntityGate.TRANSITION_NONE, g.beginTransition(GateMode.VISIBLE));
        assertTrue(g.onServerSpawn(), "natural spawn must pass in VISIBLE mode");
        assertTrue(g.clientTracked());
    }

    @Test
    void serverDestroyResetsTrackingAndBlocksSyntheticReveal() {
        EntityGate g = gate(GateMode.HIDDEN);
        g.onServerSpawn();
        g.onServerDestroy();
        assertTrue(g.serverRemoved());
        assertFalse(g.serverTracked());
        assertEquals(EntityGate.TRANSITION_NONE, g.beginTransition(GateMode.VISIBLE));
        assertFalse(g.clientTracked());
    }

    @Test
    void strippedSpawnPasses() {
        EntityGate g = gate(GateMode.STRIPPED);
        assertTrue(g.onServerSpawn());
        assertTrue(g.clientTracked());
        assertEquals(EntityGate.TRANSITION_NONE, g.beginTransition(GateMode.VISIBLE));
    }

    @Test
    void visibleToHiddenThenRevealAgain() {
        EntityGate g = gate(GateMode.VISIBLE);
        g.onServerSpawn();
        assertEquals(EntityGate.TRANSITION_SEND_DESTROY, g.beginTransition(GateMode.HIDDEN));
        assertEquals(EntityGate.TRANSITION_SEND_SPAWN_BUNDLE, g.beginTransition(GateMode.VISIBLE));
        // hide again
        assertEquals(EntityGate.TRANSITION_SEND_DESTROY, g.beginTransition(GateMode.HIDDEN));
    }
}
