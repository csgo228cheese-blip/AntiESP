package dev.serverdev.antiesp.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VisibilityStateMachineTest {
    private static final int V = VisibilityStateMachine.LEVEL_VISIBLE;
    private static final int S = VisibilityStateMachine.LEVEL_STRIPPED;
    private static final int H = VisibilityStateMachine.LEVEL_HIDDEN;

    @Test
    void immediateTransitionsWithDefaults() {
        VisibilityStateMachine m = new VisibilityStateMachine(V);
        assertEquals(H, m.update(H, 1, 1));
        assertEquals(V, m.update(V, 1, 1));
    }

    @Test
    void hideHysteresisRequiresConsecutiveBlocked() {
        VisibilityStateMachine m = new VisibilityStateMachine(V);
        assertEquals(V, m.update(H, 2, 1));
        assertEquals(1, m.blockedStreak());
        assertEquals(V, m.update(V, 2, 1), "positive evaluation resets blocked streak");
        assertEquals(0, m.blockedStreak());
        assertEquals(V, m.update(H, 2, 1));
        assertEquals(H, m.update(H, 2, 1));
        assertEquals(0, m.blockedStreak());
    }

    @Test
    void showHysteresisRequiresConsecutiveVisible() {
        VisibilityStateMachine m = new VisibilityStateMachine(H);
        m.update(V, 1, 3); // streak 1 -> hidden state stays, wait: showAfter=3
        assertEquals(H, m.level());
        m.update(H, 1, 3);
        assertEquals(0, m.visibleStreak());
        m.update(V, 1, 3);
        m.update(V, 1, 3);
        assertEquals(V, m.update(V, 1, 3));
    }

    @Test
    void orderedLevelsVisibleToStrippedToHidden() {
        VisibilityStateMachine m = new VisibilityStateMachine(V);
        assertEquals(S, m.update(S, 1, 1));
        assertEquals(H, m.update(H, 1, 1));
        assertEquals(S, m.update(S, 1, 1));
        assertEquals(V, m.update(V, 1, 1));
    }

    @Test
    void resetAndMapping() {
        VisibilityStateMachine m = new VisibilityStateMachine(H);
        m.reset(V);
        assertEquals(V, m.level());
        assertEquals(GateMode.VISIBLE, VisibilityStateMachine.toGateMode(m.level()));
        assertEquals(S, VisibilityStateMachine.fromGateMode(GateMode.STRIPPED));
        assertEquals(V, VisibilityStateMachine.fromGateMode(GateMode.VISIBLE));
        assertEquals(H, VisibilityStateMachine.fromGateMode(GateMode.HIDDEN));
    }
}
