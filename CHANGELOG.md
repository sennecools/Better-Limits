# Changelog

## 1.1.0

**Before you update:** with FTB Chunks installed, players can now only place limited blocks in chunks claimed by their
own team. This is also on for existing configs. Add `"requireOwnClaim": false` to `config/betterlimits.json` to let
them place anywhere again. Unclaiming a chunk drops its tracked limited blocks with either setting.

**Back up your world first**, or at least `<world>/data/betterlimits/placements.json`. Records from 1.0.0 are read
automatically, but 1.1.0 saves them in a new format (version 2, with a `teamId` per block) that 1.0.0 cannot load. To go
back to 1.0.0 you need that backup.

- New setting `requireOwnClaim`, `true` when left out. Unclaimed chunks and chunks of allied teams are refused. Without
  FTB Chunks the setting does nothing and players can place limited blocks as before.
- Team counts now follow the claim: a block counts for the team that owns the chunk, also after the player who placed it
  leaves the party. Player counts stay with the player who placed the block. Blocks outside any claim count for the
  current team of the player who placed them.
- `betterlimits.bypass` only skips the caps. Operators also need their own team's claim while `requireOwnClaim` is on.
- A team that ends up over its cap keeps its blocks, but cannot place more until it is below the cap again.
- When a chunk is unclaimed, its tracked limited blocks drop as items. Unloaded chunks wait in a queue that survives
  restarts, also if the chunk is claimed again in the meantime. The owner of the team gets a message, at the next login
  if they are offline.
- Limited blocks that mods write straight into the world are now checked too, including the Mekanism Cardboard Box,
  Building Gadgets 2 and Oritech.
- Updates to a block that stays the same block are not counted as a new placement.

## 1.0.0

First release, for NeoForge 1.21.1. Server-side only.

- Placement caps per player and per FTB team for single blocks or groups of blocks.
- Team counts follow the current members, so leaving a team, placing and rejoining gains nothing.
- Fake players cannot place limited blocks; other non-player placements count for the owner of the FTB Chunks claim.
- Action bar counts on placement and when switching to a limited block.
- `/limits` menu with your own and your team's blocks, a temporary highlight through walls and a clean-up button.
- `/limits admin reload`, `/limits admin inspect` and `/limits admin clean`.
