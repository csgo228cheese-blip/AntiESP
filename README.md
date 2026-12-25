# AntiESP

Packet-level, ray-traced **entity** visibility for **Paper 1.21.0–26.4.0**. Entities that an
observer cannot legitimately see — behind walls, in caves, through partial block shapes
or beyond the camera's line of sight — are never spawned on that client; when they
become visible, a complete spawn bundle is reconstructed.

The player pass follows the **nameplate radius** (64 blocks by default, the same whether the
target sneaks or not): no information about a player is sent beyond it. A player without
invisibility whose nameplate is visible can be seen through walls inside the radius; sneaking
and invisible players are hidden behind terrain and need a clear line of sight. Mobs in mines
are hidden whenever they are not visible; mobs on the surface stay visible. Dropped items and
XP orbs are never hidden. Protection is enabled in the Overworld and disabled by default in
Nether and End worlds. A glowing entity is exempt from every AntiESP rule for as long as the
effect lasts.

AntiESP is the entity module of the ServerDev stack:

| Module | Responsibility |
|---|---|
| [AntiCore](https://github.com/csgo228cheese-blip/AntiCore) | Terrain cache, ray tracing and visibility core |
| [AntiFreecam](https://github.com/csgo228cheese-blip/AntiFreecam) | Terrain and block visibility |
| **AntiESP** (this plugin) | Entity visibility: packet-level hiding with ray-traced line of sight |
| [AntiXray](https://github.com/csgo228cheese-blip/AntiXray) | Ray-traced ore hiding |
| [AntiBaritone](https://github.com/csgo228cheese-blip/AntiBaritone) | Baritone and pathfinding-automation detection (standalone; shares only PacketEvents) |
| [AntiScope](https://github.com/csgo228cheese-blip/AntiScope) | Client mod detection, device ids and persistent player statistics (standalone; shares only PacketEvents) |
| [AntiCheat](https://github.com/csgo228cheese-blip/AntiCheat) | Simulation anticheat with ServerDev detection extensions |

## Requirements

* Paper 1.21.0–26.4.0 (or a compatible fork)
* Java 21 for 1.21.x, Java 25 for 26.x
* [AntiCore](https://github.com/csgo228cheese-blip/AntiCore) 1.9.2 or newer
* PacketEvents 2.15.1 (installed as a server plugin)

26.4.1 is not supported until PacketEvents 2.15.2 is released. 1.20.x is not supported.

## Build

Run `mvn clean install` in the matching AntiCore 1.9.2 checkout first for a local build.

```bash
mvn clean package
```

The shaded plugin is written to `target/antiesp-1.5.2.jar`.

Run the unit tests with:

```bash
mvn test
```

## Install

1. Put `packetevents-spigot-2.15.1.jar` and `AntiCore-1.9.2.jar` in `plugins/`.
2. Put `antiesp-1.5.2.jar` in `plugins/`.
3. Restart the server. The default `config.yml` is created on first start.

AntiESP is a Paper plugin (`paper-plugin.yml`, no Bukkit `plugin.yml`) and declares AntiCore as a
required dependency with `join-classpath: true`.

## Features

* Pre-spawn interception: hidden entities never flash for one tick.
* Full spawn reconstruction on reveal: spawn, metadata, equipment, effects, head yaw,
  velocity, passengers and leash.
* Ray tracing against real block collision shapes (slabs, stairs, walls, closed doors,
  trapdoors, chests, snow layers, …). Glass, panes, leaves, fences, bars and liquids are
  see-through. The ray/LOS primitives come from AntiCore; AntiESP keeps its shape-accurate
  occlusion cache because entity hitboxes need partial collision boxes. AntiCore's
  `raycast.strict` (default true) tests the target's own block cell too, so partial blocks
  between the eye and the target sample cannot be skipped; only a hit exactly at the sample
  endpoint is ignored. Set it false for legacy target-cell exclusion.
* Surface exemption (**on by default**): non-player entities in the top `surface.layers`
  blocks of their column stay visible without a ray test, so mobs on the surface are visible.
  The surface is the highest solid landscape block; water, leaves and logs are skipped, so a
  tree canopy or an ocean never pushes the band up and hides the ground below it.
* Dense hitbox-silhouette rays (centre ray first, then an edge-first stratified grid, default 81
  samples per viewpoint via `performance.los-samples`) that reveal targets visible only through
  narrow passages, doorways or slits. Strict mode can stop after a blocked centre ray if every
  ray to the hitbox crosses a region filled entirely by full cubes. A gap or a partial block
  in that region keeps the full sampling path. AntiESP clips each F5 camera lazily once per
  observer scan and still tests each target from the applicable viewpoints.
* Hides entity packets for mobs, players, projectiles and other non-loot entity types
  (configurable target rules: `ALL`, `MOBS_ONLY`, `OFF`, legacy `PLAYERS_ONLY`).
  Loot drops (`ITEM`) and `EXPERIENCE_ORB` entities are always visible, so killed-mob drops
  and block drops never disappear for a filtered observer.
* **Player nameplate gate**: no spawn/metadata/equipment/effect/waypoint packet for a
  player beyond the nameplate radius (64 blocks by default, with no sneaking reduction).
* **Naked through walls**: a non-sneaking, non-invisible player inside the radius with a
  visible nameplate but without line of sight is sent as body only - armour, held items,
  potion effects and unsafe metadata are stripped (`players.through-walls: NAKED`; `HIDE`
  and `FULL` are also available). Sneaking or invisible players do not get this shortcut:
  they are hidden behind landscape unless line of sight is clear. Damage events, hurt/status
  packets, attributes and legacy spawn metadata are neutralised as well; the hiding itself
  lives in AntiCore's `EntityInfoService`.
* **Permanent decoys**: even a fully visible player is sent with equipment stack counts of
  64, fake enchantments, full displayed durability (damage component reset to 0), fake
  health/absorption and fake max-health/armor/toughness/attack-damage attributes, while the
  real item type and enchantment glint are preserved. Server-side durability and item
  breaking are untouched, so break events/sounds still occur normally. Controlled by
  AntiCore's `entity-info.spoof-visible`.
* **Invisible players** are only known inside the nameplate radius; beyond it the client
  receives no information about them at all.
* **Glowing exemption**: any entity with the Glowing effect (potion or `/glow`) is fully
  exempt from hiding, distance, stripping and invisibility rules inside AntiESP's scan
  radius (`visibility.max-distance`, 64 blocks by default) until the effect ends; the
  expiry event re-evaluates it immediately. Raise `visibility.max-distance` to 128 if you
  want the glow outline to follow server player tracking range.
* **Underground mobs**: a mob in a mine/cave below the surface is hidden whenever it is
  not visible; if the player genuinely sees it (a cave, a hole, a ledge) it stays visible
  and hittable, and a mob on the surface stays visible via the surface exemption. The old
  `mobs.always-hide-below-surface` behaviour was removed because it destroyed aimed-at mobs.
* **Nether/End defaults**: protection is enabled in `world` and disabled by default in
  `world_nether` and `world_the_end` (and any `*_nether` / `*_the_end` world without an
  override). Set `worlds.world_nether.enabled: true` / `worlds.world_the_end.enabled: true`
  to enable it there.
* Hiding is **packet-level** (destroy / synthetic spawn bundle / metadata+equipment
  filtering), not `Player#hideEntity`: only packet control allows a naked-through-wall
  state, armour stripping and an exact glowing exemption.
* Leak hardening: entity sounds, positional sounds/particles near hidden entities,
  locator-bar waypoints, passengers, leashes, item pickup, damage sources and
  block-break animations.
* Lifecycle handling: join/quit, respawn, world change, chunk unload, entity removal,
  game-mode change, bypass permission and config reload.
* Optional `WorldVisibilityService` / `AntiEspApi` services for other plugins.

## Configuration

`config.yml` is documented inline. Important knobs:

| Key | Default | Meaning |
| --- | --- | --- |
| `performance.check-interval-ticks` | 2 | evaluation cadence |
| `performance.max-rays-per-tick` | 4800 | per-pass ray budget (keeps evaluation well below one tick) |
| `performance.los-samples` | 81 | rays sampled across the target silhouette per viewpoint (centre ray first; catches narrow passages) |
| `visibility.max-distance` | 128 | AntiESP scan/reveal radius; set above the server's `entity-tracking-range` so mobs are not cut off before vanilla tracking (default Spigot tracking: mobs 96, players 128; players still obey the 64-block nametag gate) |
| `visibility.observer-spectator` | `HIDE` | apply raycast to spectators too; `BYPASS` lets staff in `/gm 3` see all entities |
| `visibility.hide-after-blocked-checks` | 2 | hysteresis before hiding (stops flicker) |
| `third-person.*` | enabled | F5 camera simulation |
| `prediction.*` | enabled | one-tick movement extrapolation |
| `targets.mode` | ALL | `ALL` (players + mobs), `MOBS_ONLY`, `OFF`, legacy `PLAYERS_ONLY` |
| `targets.glowing-through-walls` | true | glowing entities are exempt from all hiding |
| `players.nametag-gate` | true | no player information beyond the nameplate radius |
| `players.nametag-radius` | 64.0 | player radius (blocks), same while sneaking |
| `players.through-walls` | NAKED | `NAKED`, `HIDE` or `FULL` behind walls inside the radius while the nameplate is visible; sneaking/invisible players follow line of sight |
| `mobs.always-hide-below-surface` | false | deprecated; parsed for compatibility, no effect |
| `nametag.behind-walls` | HIDE | full anti-ESP or nametag-only mode |
| `surface.keep-visible` | true | keep non-player entities in the top surface layers visible without a ray test; mobs in mines still require line of sight |
| `worlds.world_nether.enabled` | false | Nether protection is off by default; enable explicitly if wanted |
| `worlds.world_the_end.enabled` | false | End protection is off by default; enable explicitly if wanted |
| `surface.layers` | 5 | surface band height, matches AntiFreecam's `surface-layers` |
| `leaks.*` | all on | entity sound/particle/waypoint filtering |
| `cache.section-ttl-ticks` | 0 | optional safety refresh for edits that bypass events and commands |

## Nameplate radius and graphics settings

AntiESP uses a fixed server-side nameplate radius (`players.nametag-radius`, default 64
blocks) with **no sneaking reduction**: a sneaking player is not hidden earlier merely for
sneaking.

* a player/mob nameplate renders up to **≈64 blocks**;
* the **Entity Distance** video setting (50%–500%, 100% = 160 blocks) scales the distance at
  which entity *models* are rendered. It does **not** extend the 64-block nameplate limit;
  render distance can still clip entities earlier;
* the server must track the entity too. Paper's default `entity-tracking-range.players` is
  128 blocks, above the client's 64; setting it lower in `spigot.yml` would become an
  additional cap. AntiESP's own hard limit is `visibility.max-distance` (default 64).

The effective scan radius is `max(visibility.max-distance, players.nametag-radius)`.
Inside the radius, through-wall visibility (`players.through-walls`) is allowed only while
the target's nameplate is visible, i.e. the player is not sneaking, not invisible and not a
spectator. Otherwise terrain line of sight decides: visible in the open, hidden behind
landscape.

### Behaviour matrix

| Observer A sees target B… | Result |
|---|---|
| B is a player, clear line of sight, inside radius | full player with equipment/effects |
| B is a non-sneaking, non-invisible player behind a wall inside the radius, `through-walls: NAKED` | body only, no armour/hands/effects |
| B is a non-sneaking, non-invisible player behind a wall inside the radius, `through-walls: HIDE` | hidden until line of sight is clear |
| B is a non-sneaking, non-invisible player behind a wall inside the radius, `through-walls: FULL` | full player with equipment |
| B is a **sneaking** player behind a wall inside the radius | hidden (terrain line of sight decides) |
| B is a **sneaking** player in the open inside the radius | visible (the radius is not reduced to 32) |
| B is an **invisible** player behind a wall inside the radius | hidden (line of sight decides; no through-wall body) |
| B is a player beyond the radius (64, same while B sneaks) | no packets at all, invisible or not |
| B has the Glowing effect | fully visible to every observer inside the scan radius, no distance/strip/invisibility rules while it lasts |
| B is a normal mob in a mine/cave below the surface, no line of sight | hidden |
| B is a normal mob in a mine/cave below the surface, clear line of sight | visible and hittable |
| B is a normal mob on the surface | visible (surface exemption; `surface.keep-visible: true` by default) |
| B is a dropped item (`ITEM`) or XP orb (`EXPERIENCE_ORB`) | always visible, never hidden |
| `targets.mode: MOBS_ONLY` | players are never filtered; non-player entities follow the mob rules |
| `targets.mode: OFF` | AntiESP filters nothing |

## Localization and per-world

`language: en_EN|ru_RU` selects `messages.yml` or `messages_ru_RU.yml`;
`player-locale: true` follows each player's `Player#locale()` (`ru` → Russian, any other
locale → English); console/non-player senders use `language`.
`update-check: true` performs one asynchronous GitHub release check on startup.

`worlds.<worldName>` accepts a boolean (`false` disables AntiESP there) or an object:
`enabled`, `max-distance`, `through-walls`, `nametag-gate`. The generated defaults enable
the Overworld (`world`) and disable `world_nether` and `world_the_end`; worlds with no
override named `*_nether` or `*_the_end` are also disabled by default. Set
`enabled: true` for those worlds to turn protection on there. The deprecated
`mobs-always-hide-below-surface` key is still accepted but ignored. World names are Bukkit
names - the same names Multiverse-Core uses (`/mv list`).

## Commands and permissions

| Command | Permission | Description |
| --- | --- | --- |
| `/antiesp help` | `antiesp.command.help` | command list |
| `/antiesp status` | `antiesp.command.status` | effective settings and gate counts |
| `/antiesp stats` | `antiesp.command.stats` | ray/eval/transition counters |
| `/antiesp reload` | `antiesp.command.reload` | reload configuration |
| `/antiesp ray <x0> <y0> <z0> <x1> <y1> <z1>` | `antiesp.command.ray` | test occlusion in your world |
| `/antiesp bench [rays\|build]` | `antiesp.command.bench` | micro-benchmark |
| `/antiesp debug [player]` | `antiesp.command.debug` | dump nearby gates |

`antiesp.admin` (default `op`) grants every `antiesp.command.*` node as a child.
`antiesp.bypass` (default `false`) lets an observer see every entity without the
command nodes. Alias: `/aesp`.

## Integration

AntiESP registers `dev.serverdev.vision.api.WorldVisibilityService` and `AntiEspApi`
through Bukkit's `ServicesManager`. The shared voxel ray caster, section masks and LOS
tester and player-information hiding/decoy service live in AntiCore; AntiESP owns only the entity
decision, packet gating and its shape-accurate occlusion cache. AntiCore, AntiFreecam and AntiESP
each own one job: terrain, terrain policy and entities. Synthetic packets are routed through
AntiCore's observed send path at LOWEST priority so AntiCheat's outgoing entity replication sees
the exact client state (cancelled packets are skipped by AntiCheat).

## License

MIT — see `LICENSE`.






