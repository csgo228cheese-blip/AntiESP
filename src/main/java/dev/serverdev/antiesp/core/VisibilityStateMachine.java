package dev.serverdev.antiesp.core;

/**
 * Per (observer, target) visibility state machine with asymmetric hysteresis.
 *
 * <p>The state is an ordered "hiddenness" level: VISIBLE(0) &lt; STRIPPED(1) &lt; HIDDEN(2).
 * Moving to a more hidden level requires {@code hideAfter} consecutive negative evaluations
 * (default 1 = immediate), moving to a more visible level requires {@code showAfter} consecutive
 * positive evaluations (default 1). The engine folds movement prediction into the desired level, so a
 * target that is about to become visible is not hidden and a hidden target is revealed one check early,
 * which prevents one-tick pop-in without exposing hidden entities (pre-reveal only happens when the
 * predicted line of sight is already clear).
 */
public final class VisibilityStateMachine {
    public static final int LEVEL_VISIBLE = 0;
    public static final int LEVEL_STRIPPED = 1;
    public static final int LEVEL_HIDDEN = 2;

    private int level;
    private int blockedStreak;
    private int visibleStreak;

    public VisibilityStateMachine(int initialLevel) {
        this.level = initialLevel;
    }

    public int level() {
        return level;
    }

    public int blockedStreak() {
        return blockedStreak;
    }

    public int visibleStreak() {
        return visibleStreak;
    }

    /**
     * Feeds one evaluation.
     *
     * @param desiredLevel   LEVEL_VISIBLE, LEVEL_STRIPPED or LEVEL_HIDDEN
     * @param hideAfter      consecutive blocked evaluations before moving to a more hidden level (>= 1)
     * @param showAfter      consecutive visible evaluations before moving to a more visible level (>= 1)
     * @return the new level
     */
    public int update(int desiredLevel, int hideAfter, int showAfter) {
        if (desiredLevel < LEVEL_VISIBLE) desiredLevel = LEVEL_VISIBLE;
        if (desiredLevel > LEVEL_HIDDEN) desiredLevel = LEVEL_HIDDEN;
        if (desiredLevel == level) {
            blockedStreak = 0;
            visibleStreak = 0;
            return level;
        }
        if (desiredLevel > level) {
            // moving towards hidden
            blockedStreak++;
            visibleStreak = 0;
            if (blockedStreak >= Math.max(1, hideAfter)) {
                level = desiredLevel;
                blockedStreak = 0;
            }
        } else {
            // moving towards visible
            visibleStreak++;
            blockedStreak = 0;
            if (visibleStreak >= Math.max(1, showAfter)) {
                level = desiredLevel;
                visibleStreak = 0;
            }
        }
        return level;
    }

    /** Forces a state without hysteresis (config reload, bypass, initial evaluation). */
    public void reset(int newLevel) {
        this.level = clamp(newLevel);
        this.blockedStreak = 0;
        this.visibleStreak = 0;
    }

    public static int clamp(int level) {
        return level < LEVEL_VISIBLE ? LEVEL_VISIBLE : Math.min(level, LEVEL_HIDDEN);
    }

    public static int toGateMode(int level) {
        switch (level) {
            case LEVEL_VISIBLE:
                return GateMode.VISIBLE;
            case LEVEL_STRIPPED:
                return GateMode.STRIPPED;
            default:
                return GateMode.HIDDEN;
        }
    }

    public static int fromGateMode(int mode) {
        switch (mode) {
            case GateMode.VISIBLE:
                return LEVEL_VISIBLE;
            case GateMode.STRIPPED:
                return LEVEL_STRIPPED;
            default:
                return LEVEL_HIDDEN;
        }
    }
}
