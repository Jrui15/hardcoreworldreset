# Hardcore World Reset Continued

A Fabric mod that erases the world and creates a new one when a player dies in a
hardcore world, without closing the game or server.

This is an unofficial continuation of
[Hardcore World Reset](https://www.curseforge.com/minecraft/mc-mods/hardcore-world-reset)
by FrankLoq, which is discontinued. FrankLoq is not involved in this version, so please
don't send them bug reports about it.

**This mod permanently erases worlds. Back up anything you want to keep.**

## Minecraft versions

| Minecraft | Code | Download |
|---|---|---|
| 26.4.x (26.4 and 26.4.1 tested) | [`main`](https://github.com/Jrui15/hardcoreworldreset/tree/main) | [Releases](https://github.com/Jrui15/hardcoreworldreset/releases) |
| 26.3 | [`main`](https://github.com/Jrui15/hardcoreworldreset/tree/main) | [Releases](https://github.com/Jrui15/hardcoreworldreset/releases) |
| 1.21.1 | [`1.21.1`](https://github.com/Jrui15/hardcoreworldreset/tree/1.21.1) | Source only: the original code, which resets every world |

`main` builds a separate JAR for 26.3 and for 26.4.x. Use the one whose file name ends with your
Minecraft version. 1.21.1 has its own branch.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.20.0 or newer (0.19.5 is enough for
   Minecraft 26.3). Java 25 is required.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for your Minecraft version and the matching mod JAR in your `mods` folder.
3. Remove the original Hardcore World Reset if you have it. Both use the same mod ID, so
   they can't be installed together.

## Changes from the original

- Runs on Minecraft 26.3 and 26.4.x.
- Dying only resets hardcore worlds. Other worlds keep normal death and respawning.
- Safety checks run before anything is erased. If one fails, the server stops and the old
  world is kept.
- If a reset is interrupted, the world is blocked from loading until it has been checked.

## What it does

- When a player dies in a hardcore world, a five-second countdown starts. Everyone is
  then moved to a waiting area while the Overworld, Nether and End are recreated.
- Inventories, ender chests, experience, statistics and advancements are cleared.
- In non-hardcore worlds, players die and respawn normally.
- Each run is recorded: how long it lasted, who died and how. Deaths are also counted per
  player. Both are saved with the world and kept after a reset.

## Commands

All commands except `timeRemaining`, `history` and `deaths` require operator permissions.
In singleplayer, the world owner can also use `nextSeed`, even with commands turned off.

| Command | Effect |
|---|---|
| `/hwr on`, `/hwr off` | Turn resets on death on or off until the server restarts |
| `/hwr stopCountdown` | Cancel a countdown or scheduled reset |
| `/hwr startTimer <minutes>` | Reset repeatedly on a timer, in any world, hardcore or not |
| `/hwr timeRemaining` | Show the time until the scheduled reset |
| `/hwr reuseSameSeed <true\|false>` | Keep the same seed after each reset |
| `/hwr nextSeed <seed>` | Choose the seed for the next world only. Use `clear` instead of a seed to undo it |
| `/hwr history [page]` | Show past runs, newest first, and the longest run |
| `/hwr deaths [page]` | Show how many times each player has died, most deaths first |
| `/hwr alwaysShowActionBar <true\|false>` | Always show the timer above the hotbar |

## Building

See [docs/26.3-port.md](docs/26.3-port.md) for build, test and recovery instructions.

## AI disclosure

Most of what this version adds to the original mod was written with generative AI tools:
the ports to newer Minecraft versions, the later fixes, the tests and this documentation.
Jrui15 directed the work and tested it in the game. This applies only to the changes made
here, not to FrankLoq's original mod.

## Credits and license

- Original mod: FrankLoq
  ([CurseForge](https://www.curseforge.com/minecraft/mc-mods/hardcore-world-reset),
  [source](https://github.com/FrankLoq/hardcoreworldreset))
- 26.3 version and later changes: maintained by Jrui15, written mostly with AI tools

Released under the [MIT License](LICENSE), the same license as the original.
