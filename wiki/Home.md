# XaliRefer

**XaliRefer** gives every player on your **Paper** or **Folia** server their own personal join address, like `audizian.example.com`. When a friend joins with that address and plays actively long enough, the referral completes. The referrer earns a point, both players get a message, reward commands run, and leaderboards update automatically.

> [!NOTE]
> XaliRefer only counts **active** playtime — AFK time never counts. Active playtime comes from [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/), which must be installed with XaliRefer.

## Features

- **Personal join addresses** — Players share `<name>.<domain>` using a wildcard DNS record. New friends never need to type a referral code.
- **Active playtime checks** — Reads active playtime straight from XaliPlaytime and shows live progress between database saves.
- **Fair alt review** — Blocks self-referrals and referral loops. Uses a **claim window** (how long a new player has to pick who invited them) and optional **lock-in** (once locked in, a player can't switch referrers later). Also logs join IP addresses so staff can review suspected **alts** (a second account owned by the same person) without blocking roommates or families.
- **Flexible rewards and hooks** — Runs console commands on completion, draws weighted raffles, connects with [XaliMenu](https://wiki.xalitoria.com/xali-menu/) and ConditionalEvents for milestone tiers, and supports outgoing and incoming HTTP webhooks.
- **No-reset leaderboards** — Tracks `day`, `week`, `month`, `year`, rolling windows (like the last 7 or 30 days), and `all`. Counts completions by date, so totals never need to be wiped.
- **Velocity network support** — An optional Velocity relay forwards each player's join address to backend servers sharing one MariaDB or MySQL database. Optional **Redis** (a fast shared memory server) adds instant alerts and cache clearing across servers.

## Requirements

| Software | Required | Role |
|---|---|---|
| [Paper](https://papermc.io/downloads/paper) or [Folia](https://papermc.io/software/folia) 26.x (Java 25) | **Yes** | Runs `xali-refer-<version>-paper.jar` (Folia-safe). |
| [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) | **Yes** | Counts active playtime and alerts XaliRefer as players earn time. |
| `xali-refer-<version>-velocity.jar` | Behind [Velocity](https://papermc.io/downloads/velocity) 4 | Sends each player's join address over a tamper-proof channel. Not needed on single servers (`proxy.enabled: false`). |
| [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI) | Optional | Adds `%xrefer_...%` placeholders for scoreboards, TAB, holograms, chat, and menus. |
| [XaliMenu](https://wiki.xalitoria.com/xali-menu/) | Optional | Adds ready-made GUI menus (`xalirefer:refer`, `xalirefer:top`), catalogs, actions, conditions, and activators. |
| [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) / [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/) | Optional | Hides vanished staff from admin lists, menus, `%xrefer_online_active%`, API results, and tab completion. |
| [ConditionalEvents](https://www.spigotmc.org/resources/conditionalevents-custom-actions-for-specific-events.82271/) | Optional | Listens to XaliRefer events for tiered milestone rewards or custom claim rules. |

## Quick Start

1. Add a wildcard DNS record (`*.example.com`) pointing to your Velocity proxy or standalone Paper/Folia server.
2. Drop **XaliPlaytime** and `xali-refer-<version>-paper.jar` into each Paper/Folia server's `plugins/` folder.
3. Behind Velocity, also drop `xali-refer-<version>-velocity.jar` into Velocity's `plugins/` folder and turn on modern forwarding. On a single server, set `proxy.enabled: false`.
4. Start the server once, update `plugins/XaliRefer/config.yml`, and run `/refer admin reload`:

   **File:** `plugins/XaliRefer/config.yml`
   ```yaml
   domain: "example.com"          # Players share <name>.example.com

   proxy:
     enabled: false               # Single server; set to true behind Velocity

   playtime:
     requirement: "2h"            # Active playtime needed to finish a referral

   completion:
     commands:                    # Console commands run when a referral completes
       - "eco give {referrer} 500"
       - "eco give {player} 250"
   ```

5. Join from another account using `<yourname>.<domain>` and check your status with `/refer` and `/refer list`.

   **What you see in-game:**

   ```text
   XALIREFER > Steve
   Address: Steve.example.com
   Referrals: 12 (10 from players, 2 bonus)
   Position: #3
   Still playing for it: 2
   Your referral by Alice: 1 hour, 15 minutes/2 hours (62%)
   ```

## Documentation

| Page | Contents |
|---|---|
| [Installation](Installation) | Requirements, Paper and Velocity setup, database setup, and building from source. |
| [Configuration](Configuration) | Starter configs, full `config.yml` and language file guide, Redis, and webhooks. |
| [Rewards and Leaderboards](Rewards-and-Leaderboards) | How referrals work, completion rewards, milestone tiers, bonuses, raffles, and leaderboard periods. |
| [Network and Domains](Network-and-Domains) | Wildcard DNS, creator join addresses, Velocity relay security, multi-server sync, and alt review. |
| [Commands and Permissions](Commands-and-Permissions) | Common examples, all player and admin commands, permission nodes, and LuckPerms setup. |
| [Placeholders](Placeholders) | Scoreboard, hologram, chat, and XaliMenu examples, plus every `%xrefer_...%` and message placeholder. |
| [Public API](Public-API) | Gradle and Maven setup, `XaliReferApi`, models, async Bukkit events, and ConditionalEvents examples. |
| [Troubleshooting](Troubleshooting) | Clear causes and fixes for startup errors, ignored domains, Velocity forwarding, stuck referrals, and webhooks. |

## External Resources

- **GitHub**: [Xalitoria/xali-refer](https://github.com/Xalitoria/xali-refer) ([Releases](https://github.com/Xalitoria/xali-refer/releases), [Issues](https://github.com/Xalitoria/xali-refer/issues), [License](https://github.com/Xalitoria/xali-refer/blob/main/LICENSE))
- **License**: The plugin is licensed under **GPL-3.0-or-later**. The public API (`net.xalitoria.refer:api`) is licensed under **MPL-2.0**.
- **Maven Repository**: [maven.xali.host/releases](https://maven.xali.host/releases) (`net.xalitoria.refer:api`)
- **Documentation**: [PaperMC Docs](https://docs.papermc.io/paper/), [Velocity Docs](https://docs.papermc.io/velocity/), [PlaceholderAPI Wiki](https://wiki.placeholderapi.com/), [ConditionalEvents Wiki](https://ajneb97.gitbook.io/conditionalevents/)
