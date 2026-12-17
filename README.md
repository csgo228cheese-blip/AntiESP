# AntiESP

Packet-level, ray-traced **entity** visibility for **Paper 1.21.11**. Entities that an
observer cannot legitimately see — behind walls, in caves, through partial block shapes
or beyond the camera's line of sight — are never spawned on that client; when they
become visible, a complete spawn bundle is reconstructed.

AntiESP is the entity module of a server-side visibility stack:

* **AntiFreecam** — terrain and block visibility.
* **AntiESP** — entity visibility (this plugin).
* **Orebfuscator** — visible-ore obfuscation.

## Requirements

* Paper 1.21.11 (or a compatible fork)
* Java 21
* PacketEvents 2.15.0 (installed as a server plugin)

## Build

```bash
mvn clean package
```

The shaded plugin is written to `target/antiesp-1.0.0.jar`.

Run the unit tests with:

```bash
mvn test
```

## Install

1. Put `packetevents-spigot-2.15.0.jar` in `plugins/`.
2. Put `antiesp-1.0.0.jar` in `plugins/`.
3. Restart the server. The default `config.yml` is created on first start.

## Features

* Pre-spawn interception: hidden entities never flash for one tick.
* Full spawn reconstruction on reveal: spawn, metadata, equipment, effects, head yaw,
  velocity, passengers and leash.
* Ray tracing against real block collision shapes (slabs, stairs, walls, closed doors,
  trapdoors, chests, snow layers, …). Glass, panes, leaves, fences, bars and liquids are
  see-through.
* Multi-sample hitbox rays, third-person camera clipping and one-tick movement
  prediction.
* Hides entity packets for mobs, players, items, projectiles and all other entity types
  (configurable target rules).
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
| `performance.max-rays-per-tick` | 12000 | per-pass ray budget |
| `visibility.max-distance` | 64 | hard visibility limit |
| `visibility.hide-after-blocked-checks` | 1 | hysteresis before hiding |
| `third-person.*` | enabled | F5 camera simulation |
| `prediction.*` | enabled | one-tick movement extrapolation |
| `targets.*` | ALL | entity selection and vanilla rules |
| `nametag.behind-walls` | HIDE | full anti-ESP or nametag-only mode |
| `leaks.*` | all on | entity sound/particle/waypoint filtering |
| `cache.section-ttl-ticks` | 40 | safety refresh for non-Bukkit edits |

## Commands and permissions

| Command | Permission | Description |
| --- | --- | --- |
| `/antiesp status` | `antiesp.admin` | effective settings and gate counts |
| `/antiesp stats` | `antiesp.admin` | ray/eval/transition counters |
| `/antiesp reload` | `antiesp.admin` | reload configuration |
| `/antiesp ray <x0> <y0> <z0> <x1> <y1> <z1>` | `antiesp.admin` | test occlusion in your world |
| `/antiesp bench [rays\|build]` | `antiesp.admin` | micro-benchmark |
| `/antiesp debug [player]` | `antiesp.admin` | dump nearby gates |

`antiesp.bypass` (default `op`) lets an observer see every entity.

## Integration

AntiESP registers `dev.serverdev.vision.api.WorldVisibilityService` and `AntiEspApi`
through Bukkit's `ServicesManager`. AntiFreecam and AntiESP split the work by ownership:
terrain belongs to AntiFreecam, entities to AntiESP. Neither module duplicates the
other's packet filtering.

## License

MIT — see `LICENSE`.