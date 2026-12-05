# FX Block ESP

A client-side **Fabric** mod for **Minecraft Java 26.3** that outlines the blocks you choose, through walls, with a
clean in-game GUI.

- Minecraft **26.3** · Fabric Loader **0.20.1+** · Fabric API **0.169.0+26.3** · Java **25**
- Client-side only: nothing has to be installed on the server.

> **Fair-play notice:** an ESP gives you information the game does not normally show. Do not use it on servers
> that forbid it (most multiplayer servers do). Use it in singleplayer or where it is explicitly allowed.

## Features

- **GUI on `O`** (rebindable under *Options > Controls > FX Block ESP*). Press `O` again or `ESC` to close.
  While the search box is focused, `O` is just a letter; click outside the box (or press `ESC`) to close.
- **Searchable block list** with a checkbox per block, the 15 common blocks pinned on top (Diamond Ore, Deepslate
  Diamond Ore, Ancient Debris, Nether Gold Ore, Gold Ore, Iron Ore, Emerald Ore, Redstone Ore, Lapis Ore, Coal Ore,
  Normal Vault, Ominous Vault, Chest, Ender Chest, Spawner) followed by every other block in the registry.
  Multi-word search (`deepslate ore`) works; `Selected` shows only ticked blocks; `Clear` unticks everything.
- **Normal Vault / Ominous Vault** are separate entries (they are the same block, told apart by block state).
- **Per-block colors**: click a color swatch in the list (or tick a block) to edit that block's color with the
  R/G/B sliders; `Apply to all` copies it to every selected block.
- **Settings**: ESP on/off, Outline, Fill, Distance (8-256), Outline Thickness, Fill Opacity, and
  *Reset Settings* (click twice to confirm).
- **Through walls**: boxes are drawn as vanilla "always on top" gizmos, so they ignore depth.
- **Saved automatically** to `config/fx-block-esp.json` and restored on the next launch.

## Install

1. Install Fabric Loader for Minecraft 26.3 and put **Fabric API** in `mods/`.
2. Put `FX-Block-ESP-26.3-1.0.0.jar` in `mods/`.
3. Launch with Java 25, join a world, press `O`.

## Build

Requires JDK 25.

```
./gradlew build
```

The jar is written to `build/libs/FX-Block-ESP-26.3-1.0.0.jar` (use that one, not the `-sources` jar).
Every push also builds in GitHub Actions (`.github/workflows/build.yml`); the jar is attached to the run as an artifact.

## Performance

- Chunks are tracked through Fabric's client chunk load/unload events; unloaded chunks are dropped immediately.
- Scanning is time-sliced (about 1.5 ms per tick at most), nearest chunks first.
- Chunk sections that are air-only, or whose palette cannot contain a selected block, are skipped without looking
  at a single block.
- Chunks are re-scanned every ~5 s (placed blocks appear within that time); broken blocks vanish within ~0.25 s.
- A small render list (distance-filtered, nearest first, capped at `maxBlocks`) is rebuilt a few times per second;
  each frame only walks that list.
- Nothing is scanned or drawn while ESP is off or no block is selected.

## Config (`config/fx-block-esp.json`)

| Key | Meaning |
| --- | --- |
| `enabled`, `outline`, `fill` | master switch, outline, filled faces |
| `distance` | ESP range in blocks (8-256) |
| `thickness` | outline width (0.5-8) |
| `fillOpacity` | fill opacity in percent (5-100) |
| `maxBlocks` | max boxes drawn per frame, nearest first (default 1500) |
| `selected` | selected block ids (`minecraft:diamond_ore`, `fx_block_esp:vault_ominous`, ...) |
| `colors` | per-block colors as `"#RRGGBB"`; blocks without an entry use a default/generated color |

## Troubleshooting

- **Nothing is drawn:** ESP must be ON, at least one block ticked, Outline or Fill enabled, and the block must be
  in a loaded chunk within the distance. Selecting very common blocks (stone, dirt) hits the `maxBlocks` cap.
- **Wrong key:** `O` is the default; check *Options > Controls > FX Block ESP* for conflicts.
- **Build fails after a Minecraft/Fabric update:** versions are in `gradle.properties`; check
  <https://fabricmc.net/develop> for the matching Loader/Loom/Fabric API.

## Project layout

```
build.gradle / settings.gradle / gradle.properties     Gradle + Fabric Loom (unobfuscated 26.x setup)
src/main/resources/fabric.mod.json, assets/             mod metadata, icon, language file
src/client/java/dev/fx/blockesp/
  FxBlockEspClient.java      entrypoint, O keybind, tick + chunk events
  BlockCatalog.java          block list for the GUI (common blocks first, then the registry)
  config/EspConfig.java      JSON config, colors, defaults, reset
  scan/BlockScanner.java     chunk tracking, time-sliced scanning, render list
  render/EspRenderer.java    through-wall rendering via always-on-top gizmos
  gui/EspScreen.java, Ui.java  the GUI and its small widgets
.github/workflows/build.yml  CI build
```

## License

MIT
