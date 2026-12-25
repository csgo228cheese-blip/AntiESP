# Changelog

## 1.5.2

- Reuse front and rear camera positions within a single observer scan.
- Use AntiCore 1.9.2's strict full-cube occlusion shortcut. The default 81-sample
  silhouette, target policies and global ray budget are unchanged.
- For local builds, install AntiCore 1.9.2 into Maven first.

## 1.5.1

- **Mob distance cap fixed:** `visibility.max-distance` default raised from 64 to **128**
  (and `worlds.world.max-distance` in the generated config to 128). With the old 64-block
  scan radius, surface/visible mobs disappeared as soon as the observer flew more than 64
  blocks away, even though Spigot tracks monsters/animals up to 96 blocks (and players up to
  128). AntiESP now defers to the server's own entity tracking range; actual visible distance
  is limited by `spigot.yml` `entity-tracking-range` (monsters/animals/misc 96 by default) and
  the client render distance, not by AntiESP's old 64-block cap. The player nameplate gate is
  still 64 blocks.
- If you raise `entity-tracking-range` above 128 in `spigot.yml`, raise
  `visibility.max-distance` (and `worlds.<world>.max-distance`) to at least the same value.
- No new ray-distance limit; `performance.max-rays-per-tick` remains the per-pass ray budget.

## 1.5.0

- **No sneaking radius reduction:** removed `players.sneaking-nametag-radius` (old configs
  keep loading, the key is ignored). The player radius is the same while sneaking; no
  player packets are sent beyond `players.nametag-radius` (64 by default).
- **Through-wall visibility requires a visible nameplate:** a non-sneaking, non-invisible
  player behind a wall can be seen through it inside the radius (`through-walls: NAKED` /
  `FULL`). Sneaking, invisible or spectator players are instead decided by terrain line of
  sight: visible in the open, hidden behind landscape.
- **Surface mobs visible by default:** `surface.keep-visible` now defaults to `true`; mobs
  on the surface stay visible, while mobs in mines/caves are hidden whenever they are not
  visible (clear line of sight keeps them visible and hittable).
- **Nether/End disabled by default:** generated config sets `worlds.world_nether.enabled`
  and `worlds.world_the_end.enabled` to `false` while `world` stays enabled; worlds without
  an override matching `*_nether` / `*_the_end` are disabled by default. Set
  `enabled: true` in `worlds` to opt in.
- Dropped items (`ITEM`) and `EXPERIENCE_ORB` were already never managed and remain always
  visible.
- Verified live on the 1.21.11 test stand (`tools/antiesp_rules_probe.js` 12/12):
  through-wall player visible / sneaking behind wall hidden / sneaking in open visible at
  43 and 63 blocks / invisible behind wall hidden / >64-block player hidden / item behind
  wall visible / surface mob behind wall visible / underground mob behind wall hidden and
  visible through an opening.
- Requires AntiCore 1.9.1.

## 1.4.8

- **Dense-pile LOS clustering:** targets with the same hitbox width/height within **0.5 blocks**
  share one eye/F5/prediction line-of-sight test and its ray budget (per-observer cache, cleared
  on view, velocity, config, block-cache or TTL refresh changes). A pile of 300 identical zombies
  behind a wall now costs one dense silhouette grid instead of 300: live probe `rays=896` for the
  whole hidden spawn phase versus ~60k+ unclustered, and `rays=8` for 300 visible spawns. The
  0.5-block position tolerance is a deliberate small approximation for dense piles.
- Rate-limited `HIDDEN -> VISIBLE` transitions are retried on the next pass instead of staying
  hidden until the target or observer moves; the reveal cap still applies (40/s by default).
- Requires AntiCore 1.9.1.

## 1.4.7

- Dense line-of-sight sampling across the target's projected hitbox silhouette: centre ray
  first, then an edge-first stratified grid (default 81 samples per viewpoint, configurable
  via `performance.los-samples`). Fixes targets hidden while visible through narrow passages,
  doorways and slits, and removes the 1-degree yaw flicker caused by sparse 9-point samples
  combined with third-person camera rays.
- Default per-pass ray budget raised from 1200 to 4800 to cover the denser sampling;
  `performance.max-rays-per-tick` still bounds worst-case work.
- Requires AntiCore 1.9.1.

## 1.4.6

* **Spectator observers no longer bypass entity occlusion by default.** The default `visibility.observer-spectator`
  is now `HIDE` instead of `BYPASS`; staff checking caves/mineshafts with `/gm 3`
  now get the same ray-traced mob hiding as survival observers. `BYPASS` remains available explicitly.

## 1.4.0 (2026-12-21)

* Player-information hiding and decoys moved to AntiCore (`EntityInfoService`); AntiESP keeps the
  visibility decision and delegates packet rewriting/sending.
* Permanent decoys for visible players: equipment counts, enchantments, health/absorption metadata
  and max-health/armor/toughness/attack-damage attributes are replaced deterministically; item type
  and glint are preserved.
* STRIPPED targets now neutralise attributes, entity status, hurt animation, damage events and
  legacy spawn metadata; explicit empty-equipment and effect-removal packets run through the
  observed send path.
* Packet listener lowered to LOWEST and synthetic packets routed through observed sends so
  AntiCheat's outgoing entity replication sees the final client packet stream.
* Requires AntiCore 1.5.1.

## 1.0.0 (2026-12-18)

First release of the AntiESP entity visibility module for Paper 1.21.11.

* Packet-level per-observer entity gating with pre-spawn interception and synthetic spawn bundles
  (metadata, equipment, effects, head yaw, velocity, passengers, leash, locator-bar waypoint).
* Voxel DDA ray caster against real block shapes (`Block#getCollisionShape`) with lazy section masks,
  see-through classification, third-person camera clipping, multi-sample hitboxes and velocity prediction.
* Leak hardening: entity sounds, positional sounds/particles near hidden entities, locator-bar waypoints,
  passenger lists, leashes, item collection, damage-event sources, block-break animations, face-player.
* Nametag policies `HIDE` (default) and `NAMETAG` (stripped entity), glowing/invisible/spectator/blindness/
  lava-fog rules, bypass permission, configurable entity filters.
* Lifecycle coverage for join/quit, respawn, world change, teleport, chunk unload, entity add/remove,
  game mode changes, reload and disable.
* Typed record-based configuration (`config-version: 1`), `messages.yml` with MiniMessage,
  `/antiesp status|stats|reload|ray|bench|debug`.
* Services `WorldVisibilityService` and `AntiEspApi` registered via Bukkit `ServicesManager`.
* 26 JUnit 5 tests, 54 live scenario checks, 20 edge-case live checks, spark benchmark evidence.
