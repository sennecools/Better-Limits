<!-- github-only -->
<div align="center">

# Better-Limits

**Placement limits per player and per FTB team for NeoForge servers.**

[![Minecraft version](https://img.shields.io/badge/minecraft-1.21.1-62B47A)](https://github.com/sennecools/Better-Limits)
[![Loader](https://img.shields.io/badge/loader-NeoForge-F16436)](https://github.com/sennecools/Better-Limits)
![Side](https://img.shields.io/badge/side-server--side-4FACFE)
[![License](https://img.shields.io/badge/license-MIT-lightgrey)](LICENSE)

</div>

<!-- /github-only -->
Better-Limits caps how many of a laggy or overpowered block each player and each team can have placed. Players see their
count while building and can find every block they placed.

## Compatibility

| | |
|---|---|
| **Side** | Server only. Players do not need to install Better-Limits |
| **Minecraft** | 1.21.1 |
| **NeoForge** | 21.1.234 or newer 21.1.x |
| **Java** | 21 |
| **FTB Teams** | Optional, 2101.1 or newer. Without it every player is a team of one |
| **FTB Chunks** | Optional, 2101.1 or newer. Without it only players can place limited blocks |

## Features

- **Two caps per limit:** one per player, one for the whole FTB team. Several blocks can share one limit.
- **No team hopping:** a team's count is the sum of its current members' blocks, whenever they were placed.
- **Automation is covered:** by default, machines that place as a fake player cannot place limited blocks. Other
  non-player placements count for the owner of the FTB Chunks claim, and are refused outside claims.
- **Clear feedback:** `Soul Surge: 5/8 (Team: 11/16)` in the action bar when placing or holding a limited block.
- **`/limits` menu:** your blocks and your team's blocks with coordinates and distance.
- **Highlight:** outlines one block through walls for 20 seconds, only for the player who asked. Works up to 256 blocks
  away in the same dimension.
- **Self-cleaning:** records of blocks that no longer exist are removed when a limit is hit and when `/limits` opens.

## Installation

1. Put `betterlimits-neoforge-1.21.1-<version>.jar` in the server's `mods` folder. Get it from the
   [releases page](https://github.com/sennecools/Better-Limits/releases) or [build it yourself](#building).
2. Start the server once. This creates `config/betterlimits.json`.
3. Edit that file, then run `/limits admin reload` in the console or as an operator. No restart needed.

Test your limits with a player who is not an operator: operators bypass every limit by default.

## Configuration

These are the default limits in `config/betterlimits.json`:

```json
{
  "blockFakePlayers": true,
  "limits": {
    "soul_surge": {
      "name": "Soul Surge",
      "blocks": ["industrialforegoingsouls:soul_surge"],
      "perPlayer": 8,
      "perTeam": 16
    },
    "fertile_lily_pad": {
      "name": "Fertile Lily Pad",
      "blocks": ["reliquary:fertile_lily_pad"],
      "perPlayer": 8,
      "perTeam": 16
    }
  }
}
```

| Key | What it does |
|---|---|
| `blockFakePlayers` | `true` stops machines that place as a fake player from placing limited blocks. `false` allows it inside FTB Chunks claims, counted for the claim owner. Defaults to `true` when left out |
| `limits` | The list of limits. Use `{}` to limit nothing |
| `soul_surge`, `fertile_lily_pad` | The ID of a limit. Choose your own, using `a-z`, `0-9`, `_`, `.` and `-` |
| `name` | The name players see |
| `blocks` | Block IDs that share this limit. A block can be in one limit only |
| `perPlayer` | How many one player can have placed. `-1` is unlimited, `0` forbids the block |
| `perTeam` | How many all members of a team can have placed together. `-1` is unlimited, `0` forbids the block |

The generated file also has a `_help` section with a short explanation. The mod ignores it, so you can leave or delete
it.

If you do not have Industrial Foregoing Souls or Reliquary, remove their limits. Leaving them in only logs a warning.

### Example without other mods

This complete file limits hoppers, and lets each team place 10 blast furnaces and smokers combined:

```json
{
  "blockFakePlayers": true,
  "limits": {
    "hoppers": {
      "name": "Hopper",
      "blocks": ["minecraft:hopper"],
      "perPlayer": 64,
      "perTeam": 128
    },
    "fast_furnaces": {
      "name": "Fast Furnaces",
      "blocks": ["minecraft:blast_furnace", "minecraft:smoker"],
      "perPlayer": -1,
      "perTeam": 10
    }
  }
}
```

To find a block's ID, press F3 in game and look at the block. The ID is on the right under "Targeted Block".

### Before you edit

- The file must be plain JSON: no comments and no comma after the last item. Unknown or misspelled keys are errors.
- With a broken file, `/limits admin reload` shows the problem and keeps the previous settings. The server does not
  start with a broken file; the log names the problem.
- The ID of a limit, such as `soul_surge`, is stored with every placed block. Renaming it starts that limit from zero.
- Removing or mistyping one block ID inside a limit drops the records of that block at the next check, so its placed
  blocks stop counting for good. Unknown block IDs are reported in the server log on start and on reload.

## Commands and permissions

| Command | Permission | Default | What it does |
|---|---|---|---|
| `/limits` | none | Everyone | Opens the menu. Players only, not the console |
| `/limits admin reload` | `betterlimits.admin` | Operators | Reloads the config |
| `/limits admin inspect <player>` | `betterlimits.admin` | Operators | Shows a player's counts and up to 20 coordinates per limit, also when they are offline |
| `/limits admin clean` | `betterlimits.admin` | Operators | Removes records of missing blocks in loaded chunks |
| No command | `betterlimits.bypass` | Operators | Lets a player place past every limit. Their blocks still count |

"Operators" means permission level 2 or higher. The admin commands also work from the console. A permissions mod that
supports NeoForge permissions can grant or deny both nodes per player or group.

## Good to know

- Only blocks placed while the mod is installed are counted.
- Blocks moved or created without a placement, for example by pistons, contraptions or `/setblock`, are not tracked at
  their new position.
- Records are saved with the world in `<world>/data/betterlimits/placements.json`.

## Building

You need Java 21. On Windows, use `gradlew.bat` instead of `./gradlew`.

```
./gradlew test build
```

The jar ends up in `build/libs`. Use the one without `-sources` in its name.

## License

[MIT](LICENSE)
