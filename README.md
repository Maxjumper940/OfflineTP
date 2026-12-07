# OfflineTP

Teleport to the exact spot a player logged out, with a short logout history for every player.

## Installation

1. Download `OfflineTP-1.0.1.jar` and drop it into your server's `plugins/` folder.
2. Start (or restart) the server. `plugins/OfflineTP/config.yml` is created on first start.
3. Edit the config if you want, then run `/offtp reload` or restart.

**Requirements:** Paper (or a Paper fork such as Purpur/Pufferfish) **1.21.x**, Java 21+. No other plugins are required. Folia is not supported.

## What it does

Staff often need to see where someone was when they left: a suspicious base, a stuck player, a griefing report. OfflineTP remembers each player's recent logout locations (world, coordinates, time) and lets you teleport there even when the player is offline.

## Commands

| Command | What it does |
|---|---|
| `/offtp <player>` | Teleport to that player's last logout location |
| `/offtp <player> <number>` | Teleport to an earlier logout (1 = newest) |
| `/offtp info <player>` | List their recent logouts |

## Permissions

| Permission | Default | Description |
|---|---|---|
| `offlinetp.use` | op | Use `/offtp` |

## Configuration

```yaml
history-size: 10   # how many logouts to remember per player (newest first)
```

Data is stored in `plugins/OfflineTP/logouts.yml`.

## FAQ

**What if the world is unloaded or deleted?** You get a clear message instead of an error.

**Can normal players use it?** Only if you give them `offlinetp.use`. It is meant for staff.

## Support, source and licence

- Authors: MaxJumper_ and Casual_DAViD
- Licence: MIT (see `LICENSE`). Source: https://github.com/Maxjumper940/OfflineTP
- Found a bug? Open an issue on the project's Issues link, with your server version and the console error.

## Build

```
mvn package
```

The jar is written to `target/`.
