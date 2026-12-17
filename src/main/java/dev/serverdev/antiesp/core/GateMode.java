package dev.serverdev.antiesp.core;

/** Visibility modes of a single (observer, target) gate. */
public final class GateMode {
    /** Client must not know the entity exists; all entity packets are dropped. */
    public static final int HIDDEN = 0;
    /** Client has the full entity; all entity packets pass. */
    public static final int VISIBLE = 1;
    /**
     * Client has the entity only so that its vanilla nametag is rendered (policy NAMETAG),
     * but equipment, potion effects and unsafe metadata are stripped.
     */
    public static final int STRIPPED = 2;

    private GateMode() {
    }
}
