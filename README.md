<!-- github-only -->
<div align="center">

# Better-Limits

**Placement limits per player and per FTB team for NeoForge servers.**

[![CI](https://github.com/sennecools/Better-Limits/actions/workflows/ci.yml/badge.svg)](https://github.com/sennecools/Better-Limits/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/sennecools/Better-Limits?label=version&color=blue)](https://github.com/sennecools/Better-Limits/releases)
[![Minecraft 1.21.1](https://img.shields.io/badge/minecraft-1.21.1-62B47A)](#compatibility)
[![NeoForge 21.1.234+](https://img.shields.io/badge/NeoForge-21.1.234%2B-F16436)](#compatibility)
[![Server-side](https://img.shields.io/badge/side-server--side-4FACFE)](#compatibility)
[![License: MIT](https://img.shields.io/badge/license-MIT-lightgrey)](LICENSE)

</div>

<!-- /github-only -->
Better-Limits caps how many of a laggy or overpowered block each player and each team can have placed. Players see their
count while building and can find every block they placed.

## Screenshots

| Count while placing | Every block of the team in `/limits` |
|:-:|:-:|
| ![Green "Soul Surge: 5/8 (Team: 11/16)" message above the hotbar, right after placing a Soul Surge on a machine](docs/screenshots/placement-count.png) | ![Block limits menu with the 11 Soul Surges of the team, and a tooltip with the owner, position, distance and Highlight action](docs/screenshots/team-blocks.png) |

Clicking a block in the menu outlines it for 20 seconds, also through walls:

![Aqua outline of a Soul Surge behind the wall, above a row of machines](docs/screenshots/highlight.png)

## Compatibility

| | |
|---|---|
| **Side** | Server only. Players do not need to install Better-Limits |
| **Minecraft** | 1.21.1 |
| **NeoForge** | 21.1.234 or newer 21.1.x |
| **Java** | 21 |
| **FTB Teams** | Optional, 2101.1 or newer. Without it every player is a team of one |
| **FTB Chunks** | Optional, 2101.1 or newer. Without it only players can place limited blocks, and they can do so anywhere |

## Features

- **Two caps per limit:** one per player, one for the whole FTB team. Several blocks can share one limit.
- **Own claims only:** with FTB Chunks, players can by default place limited blocks only in chunks claimed by their own
  team.
- **No team hopping:** a block in a claim counts for the team that owns the claim, also after the player who placed it
  leaves the party.
- **Automation is covered:** by default, machines that place as a fake player cannot place limited blocks. Other
  non-player placements count for the owner of the FTB Chunks claim, and are refused outside claims.
- **No packing or pasting around limits:** limited blocks from a Mekanism Cardboard Box, Building Gadgets 2 or an Oritech
  placer are checked before they appear in the world.
- **Unclaim drop queue:** when a chunk is unclaimed, its tracked limited blocks drop as items. Unloaded chunks wait in a
  queue that survives restarts.
- **Clear feedback:** `Soul Surge: 5/8 (Team: 11/16)` in the action bar when placing or holding a limited block.
- **`/limits` menu:** your blocks and your team's blocks with coordinates and distance.
- **Highlight:** outlines one block through walls for 20 seconds, only for the player who asked. Works up to 256 blocks
  away in the same dimension.
- **Self-cleaning:** records of blocks that no longer exist are removed when a limit is hit and when `/limits` opens.

## Quick start

1. Put `betterlimits-neoforge-1.21.1-<version>.jar` in the server's `mods` folder. Get it from the
   [releases page](https://github.com/sennecools/Better-Limits/releases) or [build it yourself](#building).
2. Start the server once. This creates `config/betterlimits.json`.
3. Edit that file, then run `/limits admin reload` in the console or as an operator. No restart needed.

Test your limits with a player who is not an operator: operators bypass the caps by default.

## Configuration

These are the default limits in `config/betterlimits.json`:

```json
{
  "blockFakePlayers": true,
  "requireOwnClaim": true,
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
| `requireOwnClaim` | `true` lets players place limited blocks only in chunks claimed by their own FTB team. `false` lets them place anywhere, within the caps. The [unclaim clean-up](#when-a-chunk-is-unclaimed) works with both. Does nothing without FTB Chunks. Defaults to `true` when left out, also in a config from before 1.1.0 |
| `limits` | The list of limits. Use `{}` to limit nothing |
| `soul_surge`, `fertile_lily_pad` | The ID of a limit. Choose your own, using `a-z`, `0-9`, `_`, `.` and `-` |
| `name` | The name players see |
| `blocks` | Block IDs that share this limit. A block can be in one limit only |
| `perPlayer` | How many one player can have placed. `-1` is unlimited, `0` forbids the block |
| `perTeam` | How many blocks can count for one team, see [what counts for whom](#what-counts-for-whom). `-1` is unlimited, `0` forbids the block |

The generated file also has a `_help` section with a short explanation. The mod ignores it, so you can leave or delete
it.

If you do not have Industrial Foregoing Souls or Reliquary, remove their limits. Leaving them in only logs a warning.

### Example without other mods

This complete file limits hoppers, and lets each team place 10 blast furnaces and smokers combined:

```json
{
  "blockFakePlayers": true,
  "requireOwnClaim": true,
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
| No command | `betterlimits.bypass` | Operators | Lets a player place past `perPlayer` and `perTeam`. Their blocks still count, and `requireOwnClaim` still applies to them |

"Operators" means permission level 2 or higher. The admin commands also work from the console. A permissions mod that
supports NeoForge permissions can grant or deny both nodes per player or group.

## Claims and teams

### Where players can place

This needs FTB Chunks. Without it, players can place limited blocks anywhere, within the caps.

- With `requireOwnClaim` on, the chunk the block goes into must be claimed by the player's own FTB team. Where the
  player stands does not matter.
- Unclaimed chunks and chunks of other teams are refused. Being an ally of the team that owns the chunk is not enough.
- This also applies to operators and other players with `betterlimits.bypass`, which only skips the caps.
- If FTB Chunks is installed but its claims cannot be read, the server refuses new limited placements.
  This also applies with `requireOwnClaim` off because the claim determines which team counts the block.

### What counts for whom

- A block in a claim counts for the player who placed it, and for the team that owns the claim.
- A block outside any claim counts for the player who placed it, and for the team that player is in now. That is
  every block without FTB Chunks, and blocks in unclaimed chunks with `requireOwnClaim` off.
- Counts are updated when players join or leave a party and when chunks change hands. The player's own count stays with
  the player.
- A team or player over a cap, for example after a party change, keeps every block. They cannot place more of that limit
  until they are below the cap.

### When a chunk is unclaimed

- All tracked limited blocks in the chunk are removed and drop as items on the spot, whoever placed them. This applies
  when a player or an admin unclaims the chunk, and when the claim expires.
- FTB Chunks can also unclaim land during a party change if the receiving team exceeds its chunk allowance.
  Blocks on that land drop just as they would after a manual unclaim.
- This happens with `requireOwnClaim` on and off.
- Chunks that are not loaded are put in a queue and handled the next time they load. The queue survives restarts.
- If someone claims the chunk again before it loads, the original blocks still drop.
- The owner of the team gets a chat message with the number of dropped blocks, at the next login if they are offline.
- Blocks stay in place while the `doTileDrops` game rule is off, so that nothing is lost.

## Good to know

- Only blocks placed while the mod is installed are counted.
- Mods that write blocks straight into the world are checked before the block appears. This covers the Mekanism
  Cardboard Box, Building Gadgets 2 and Oritech, among others.
- A refused unpack leaves the Mekanism box packed. An Oritech placer keeps its item when the write fails.
  Building Gadgets 2 leaves a refused paste pending so it can retry without losing the machine's data.
  Leave the pending render block in place until the claim or limit allows the paste. Breaking it can lose its contents.
- Other machines or gadgets may already have used up items or energy when a write fails. Whether anything is
  refunded depends on the other mod.
- Vanilla pistons leave limited blocks in place. Keep limited blocks off Create contraptions. If a contraption
  disassembles where a block cannot be placed, Create can lose that block.
- A direct write without a player interaction counts for the claim owner. It needs a claim even when
  `requireOwnClaim` is off. The chunk guard checks writes on the server thread.
- Updates to a block that stays the same block, such as a furnace lighting up or a hopper being powered, are not new
  placements. They are never refused or counted twice.
- Records are saved with the world in `<world>/data/betterlimits/placements.json`. Unclaimed chunks that still need
  cleaning up are in `cleanup.json` in the same folder.
- Updating from 1.0.0: back up `placements.json` first. Version 1.1.0 reads the old file automatically but saves it in a
  new format that 1.0.0 cannot load.

## Building

You need Git and Java 21. On Windows, use `gradlew.bat` instead of `./gradlew`.

```sh
git clone https://github.com/sennecools/Better-Limits.git
cd Better-Limits
./gradlew test build
```

The jar ends up in `build/libs`. Use the one without `-sources` in its name.

[CI](https://github.com/sennecools/Better-Limits/actions/workflows/ci.yml) runs the same build and tests for every push to
`main` and every pull request, and keeps the jar as an artifact.

Pushing a `v*` tag builds, tests and publishes a GitHub release. Set `mod_version` in `gradle.properties` to the same
version first, because the jar is named after it.

## License

[MIT](LICENSE)
