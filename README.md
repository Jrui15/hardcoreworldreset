# HardcoreWorldReset

A Fabric mod that erases the world and creates a new one when a player dies in a
hardcore world. This is a fork of the original mod by FrankLoq.

**This mod permanently erases worlds. Back up anything you want to keep.**

## Minecraft versions

| Minecraft | Code | Download |
|---|---|---|
| 26.3 | [`main`](https://github.com/Jrui15/hardcoreworldreset/tree/main) | [26.3-1.0.4](https://github.com/Jrui15/hardcoreworldreset/releases/tag/v26.3-1.0.4) |
| 1.21.1 | [`1.21.1`](https://github.com/Jrui15/hardcoreworldreset/tree/1.21.1) | Source only |

`main` holds the newest supported version. Each older version has its own branch.

## Install (26.3)

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.19.5 or newer. Java 25 is required.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 26.3 and the mod JAR in your `mods` folder.

## What it does

- When a player dies in a hardcore world, a five-second countdown starts. Everyone is
  then moved to a waiting area while the Overworld, Nether and End are recreated.
- Inventories, ender chests, experience, statistics and advancements are cleared.
- In non-hardcore worlds, players die and respawn normally.

## Commands

All commands except `timeRemaining` require operator permissions.

| Command | Effect |
|---|---|
| `/hwr on`, `/hwr off` | Turn resets on death on or off until the server restarts |
| `/hwr stopCountdown` | Cancel a countdown or scheduled reset |
| `/hwr startTimer <minutes>` | Reset repeatedly on a timer, in any world, hardcore or not |
| `/hwr timeRemaining` | Show the time until the scheduled reset |
| `/hwr reuseSameSeed <true\|false>` | Keep the same seed after each reset |
| `/hwr alwaysShowActionBar <true\|false>` | Always show the timer above the hotbar |

## Building

See [docs/26.3-port.md](docs/26.3-port.md) for build, test and recovery instructions.

## License

[MIT](LICENSE)
