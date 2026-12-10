# XaliRefer Wiki

**XaliRefer** is a player referral plugin for **Paper** and **Folia 26.x**, with an optional **Velocity 4** relay plugin. Each player gets a personal join address formed from their username, such as `audizian.xalitoria.com`. When a new player joins through that address and plays actively for the configured time, the referral completes: the referrer earns a point, both players receive notifications, configured console commands run, and Bukkit events, XaliMenu activators, Redis broadcasts, and webhooks fire.

> [!NOTE]
> XaliRefer counts **active** playtime only. AFK time does not advance a referral. Active playtime is measured by [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/), which is a required dependency.

## Features

- **Subdomain tracking**: Players share `<name>.<domain>` through a wildcard DNS record. Referrals register on join without manual codes.
- **Active playtime requirement**: Reads active playtime directly from XaliPlaytime and shows live progress between database saves.
- **IP logging for staff review**: Blocks self-referrals, enforces a configurable claim window and optional lock-in, and logs join IPs so staff can review suspected alts and remove or restore referrals instead of hard-blocking shared IPs.
- **Rewards and integrations**: Runs console commands on completion, draws weighted raffles, integrates with **XaliMenu** and **ConditionalEvents** for milestones, and provides authenticated outgoing and incoming HTTP webhooks.
- **Timestamped leaderboards**: Computes `day`, `week`, `month`, `year`, rolling (`rolling_day` to `rolling_year`), and `all` standings from completion timestamps. Counters are never reset.
- **Multi-server support**: Uses a signed Velocity relay (`xalirefer:main`), shared MariaDB/MySQL storage with atomic single-completion guarantees, and optional Redis pub/sub for cross-server alerts and language sync.

## Dependencies

| Plugin | Required | Role |
|---|---|---|
| [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) | **Yes** | Tracks active playtime and sends increments through `XaliPlaytimeApi`. XaliRefer disables itself if missing. |
| `xali-refer-<version>-velocity.jar` | Behind [Velocity](https://papermc.io/downloads/velocity) | Relays the join hostname over a signed plugin channel (`xalirefer:main`). Not needed on standalone servers (`proxy.enabled: false`). |
| [PlaceholderAPI](https://wiki.placeholderapi.com/) | No | Registers `%xrefer_...%` placeholders for scoreboards, TAB, holograms, chat, menus, and ConditionalEvents. |
| [XaliMenu](https://wiki.xalitoria.com/xali-menu/) | No | Provides shipped menus (`xalirefer:refer`, `xalirefer:top`), catalogs, actions, conditions, period completer, and the `xalirefer:completed` activator. |
| [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) / [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/) | No | Hides vanished staff in `/refer admin online`, `/refer admin stats`, menus, `%xrefer_online_active%`, API queries, and tab completions. Generic `"vanished"` metadata is also respected without either plugin. |
| [ConditionalEvents](https://ajneb97.gitbook.io/conditionalevents/) | No | Hooks into XaliRefer's async Bukkit events in `net.xalitoria.refer.event.*` for milestone rewards and custom claim rules. |

## Quick start

1. Add a wildcard DNS record (`*.example.com`) pointing to the Velocity proxy or standalone Paper/Folia server.
2. Install **XaliPlaytime** and `xali-refer-<version>-paper.jar` in each Paper/Folia `plugins/` directory.
3. If using Velocity, install `xali-refer-<version>-velocity.jar` in Velocity's `plugins/` directory and confirm modern forwarding is enabled in `velocity.toml` and `config/paper-global.yml`. On a standalone server, set `proxy.enabled: false`.
4. Start the server once, edit `plugins/XaliRefer/config.yml`, and run `/refer admin reload`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
domain: "example.com"

proxy:
  enabled: false # Keep true behind Velocity

playtime:
  requirement: "2h"

completion:
  commands:
    - "eco give {referrer} 500"
    - "eco give {player} 250"
```

5. Connect with `<yourname>.<domain>` from another account and verify tracking with `/refer` and `/refer list`.

## Pages

| Page | Contents |
|---|---|
| [Installation](Installation) | Requirements, Paper and Velocity setup, forwarding secret discovery, database setup, and building from source. |
| [Configuration](Configuration) | Copy-paste configs, full `config.yml` and `language/<lang>.yml` reference, Redis, and webhooks. |
| [Rewards and Leaderboards](Rewards-and-Leaderboards) | Referral lifecycle, reward commands, tiered milestones, bonuses, raffles, and leaderboard periods. |
| [Network and Domains](Network-and-Domains) | Wildcard DNS, hostname parsing, creator join domains, Velocity relay, multi-server sync, and IP alt review. |
| [Commands and Permissions](Commands-and-Permissions) | Command examples, all player and admin commands, permissions, and LuckPerms setup. |
| [Placeholders](Placeholders) | `%xrefer_...%` PlaceholderAPI reference with scoreboard, hologram, and chat examples, plus internal message placeholders. |
| [Public API](Public-API) | Gradle/Maven coordinates (`net.xalitoria.refer:api`), `XaliReferApi`, models, async Bukkit events, and ConditionalEvents examples. |
| [Troubleshooting](Troubleshooting) | Problem/Fix entries for startup failures, ignored domains, forwarding secret mismatches, stuck referrals, and placeholders. |

## External Resources

- **GitHub**: [Xalitoria/xali-refer](https://github.com/Xalitoria/xali-refer) ([Releases](https://github.com/Xalitoria/xali-refer/releases), [Issues](https://github.com/Xalitoria/xali-refer/issues), [License](https://github.com/Xalitoria/xali-refer/blob/main/LICENSE))
- **Maven Repository**: [maven.xali.host/releases](https://maven.xali.host/releases) (`net.xalitoria.refer:api`)
- **Documentation**: [PaperMC Docs](https://docs.papermc.io/paper/), [Velocity Docs](https://docs.papermc.io/velocity/), [PlaceholderAPI Wiki](https://wiki.placeholderapi.com/), [ConditionalEvents Wiki](https://ajneb97.gitbook.io/conditionalevents/)
