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

**Minecraft 1.21.1** · **NeoForge 21.1.234 or newer** · **Java 21** · Server-side, no client install needed

## Features

- **Two caps per block:** one per player, one for the whole FTB team. Several blocks can share one cap.
- **No team hopping:** a team's count is the sum of its current members' blocks, whenever they were placed.
- **Automation is covered:** fake players cannot place limited blocks. Other non-player placements count for the owner of
  the FTB Chunks claim, and are refused outside claims.
- **Clear feedback:** `Soul Surge: 5/8 (Team: 11/16)` in the action bar when placing or holding a limited block.
- **`/limits` menu:** your blocks and your team's blocks with coordinates and distance.
- **Highlight:** outlines one block through walls for 20 seconds, only for the player who asked.
- **Self-cleaning:** records of blocks that no longer exist are removed when a limit is hit and when `/limits` opens.

FTB Teams and FTB Chunks are optional. Without FTB Teams every player is a team of one. Without FTB Chunks nobody can be
held accountable for a non-player placement of a limited block, so it is refused.

## Commands

| Command | Who | What |
|---|---|---|
| `/limits` | everyone | Opens the menu |
| `/limits admin reload` | `betterlimits.admin` | Reloads the config; a broken file keeps the previous settings |
| `/limits admin inspect <player>` | `betterlimits.admin` | Counts and coordinates of a player, also offline |
| `/limits admin clean` | `betterlimits.admin` | Removes records of missing blocks in loaded chunks |

`betterlimits.bypass` lets a player place past every limit. Their blocks still count. Both permissions fall back to
operator level 2.

## Configuration

`config/betterlimits.json` is created on first start:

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

- `blocks`: every block in the list shares the caps. A block can be in one limit only.
- `perPlayer`, `perTeam`: `-1` is unlimited, `0` forbids the block.
- `blockFakePlayers`: when `false`, fake players may place limited blocks inside claims, counted for the claim owner.

The key of a limit, such as `soul_surge`, is stored with every placed block. Renaming it starts that limit from zero.

Removing or mistyping one block ID inside a limit drops the records of that block at the next check, so its placed blocks
stop counting for good. Unknown block IDs are reported in the server log on start and on reload.

## Good to know

- Only blocks placed while the mod is installed are counted.
- Blocks moved or created without a placement, for example by pistons, contraptions or `/setblock`, are not tracked at
  their new position.
- Records are saved with the world in `<world>/data/betterlimits/placements.json`.

## Building

```
./gradlew test build
```

The jar ends up in `build/libs`.

## License

[MIT](LICENSE)
