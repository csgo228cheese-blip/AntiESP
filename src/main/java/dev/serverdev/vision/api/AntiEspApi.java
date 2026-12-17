package dev.serverdev.vision.api;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Optional service published by AntiESP ({@code ServicesManager}) so other plugins (AntiFreecam,
 * anticheats, region tools) can inspect AntiESP's decisions without depending on its internals.
 */
public interface AntiEspApi {
    /** What the observer's client currently knows about the target, according to AntiESP's packet gate. */
    enum TargetState {
        /** Entity is not managed by AntiESP (different world, excluded type, observer bypasses). */
        UNMANAGED,
        /** Client has the full entity. */
        VISIBLE,
        /** Client has the entity only for its nametag; equipment/effects/unsafe metadata are stripped. */
        STRIPPED,
        /** Client has no knowledge of the entity (all entity packets are suppressed). */
        HIDDEN
    }

    TargetState getState(Player observer, Entity target);

    /** Forces a visibility re-evaluation of all targets for the observer on the next tick. */
    void requestRecheck(Player observer);

    /** Forces a visibility re-evaluation of one target for every observer on the next tick. */
    void requestRecheck(Entity target);

    /** True when the observer is exempt from entity hiding (permission, spectator policy, disabled world). */
    boolean isBypassed(Player observer);
}
