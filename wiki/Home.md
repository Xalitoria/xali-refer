# XaliRefer Wiki

**XaliRefer** is a player referral system for **Paper** and **Folia 26.x** with an optional **Velocity 4** relay plugin. Every player automatically gets a personal referral address built from their username, such as `audizian.xalitoria.com`. When a new player connects through that address and plays actively for the required duration, the referral completes: the referrer earns a point, both players are notified, configured reward commands run, and Bukkit events, XaliMenu activators, Redis broadcasts, and webhooks fire.

> [!NOTE]
> XaliRefer counts **active** playtime only. Standing in an AFK pool or leaving the client open does not complete a referral. Active time is measured by [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki), which is a required dependency.

## Core features

- **Subdomain referral tracking**: Players share `<name>.<domain>` (backed by a wildcard DNS record) so referred players are credited automatically on join—no manual referral codes required.
- **Active playtime gating**: Integrates directly with XaliPlaytime's API to credit only genuine active time, with real-time progress display between saves.
- **Abuse controls & human review**: Prevents self-referrals, enforces a configurable new-player claim window and lock-in policy, and logs join IP addresses so staff can inspect alt accounts and remove or restore unfair referrals.
- **Rewards & automation**: Runs console commands on completion, supports weighted referral raffles, integrates with **XaliMenu** and **ConditionalEvents** for milestone rewards, and exposes authenticated outgoing/incoming HTTP webhooks.
- **Time-bounded leaderboards**: Tracks standings over calendar (`day`, `week`, `month`, `year`), rolling (`rolling_day`..`rolling_year`), and `all` periods using completion timestamps—no counters are ever reset.
- **Network-ready**: Includes a signed Velocity relay plugin (`xalirefer:main`), shared MariaDB/MySQL storage with atomic single-completion guarantees, and optional Redis pub/sub for instant cross-server notifications and locale syncing.

## Dependencies

| Plugin | Required | Purpose |
|---|---|---|
| [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki) | **Yes** | Tracks active playtime and delivers increments to XaliRefer through `XaliPlaytimeApi`. XaliRefer disables if XaliPlaytime is missing. |
| `xali-refer-<version>-velocity.jar` | Behind Velocity | Relays the hostname a player connected with over a signed plugin channel (`xalirefer:main`). Not needed on standalone servers (`proxy.enabled: false`). |
| [PlaceholderAPI](https://wiki.placeholderapi.com/) | No | Registers `%xrefer_...%` placeholders for chat, scoreboards, holograms, shipped menus, and ConditionalEvents. |
| XaliMenu | No | Provides shipped GUI menus (`xalirefer:refer`, `xalirefer:top`), catalogs, actions, conditions, period completer, and the `xalirefer:completed` activator. |
| PremiumVanish / SuperVanish | No | Layered staff vanish visibility for `/refer admin online`, `/refer admin stats`, menus, `%xrefer_online_active%`, API queries, and tab completions. Generic `"vanished"` metadata is also respected without either plugin. |
| [ConditionalEvents](https://ajneb97.gitbook.io/conditionalevents/) | No | Reacts to XaliRefer's async Bukkit events in `net.xalitoria.refer.event.*` for milestone rewards and custom claim rules. |

## Quick start

1. Create a wildcard DNS record (`*.example.com`) pointing at your Velocity proxy (or standalone Paper/Folia server).
2. Install **XaliPlaytime** and `xali-refer-<version>-paper.jar` in each Paper/Folia server's `plugins/` folder.
3. If running behind Velocity, install `xali-refer-<version>-velocity.jar` in Velocity's `plugins/` folder and confirm modern forwarding is enabled in `velocity.toml` and `config/paper-global.yml`. On a standalone server, set `proxy.enabled: false` in `plugins/XaliRefer/config.yml`.
4. Start the server once, edit `plugins/XaliRefer/config.yml` to set `domain`, `playtime.requirement`, and `completion.commands`, then run `/refer admin reload`.
5. Have a friend join with `<yourname>.<domain>` and verify progress with `/refer` and `/refer list`.

## Wiki pages

| Page | Covers |
|---|---|
| [Installation](Installation) | Server requirements, Paper & Velocity setup, database configuration, forwarding secret discovery, and building from source. |
| [Configuration](Configuration) | Complete reference for `config.yml`, `language/<lang>.yml`, database, Redis, XaliMenu, and outgoing/incoming webhooks. |
| [Rewards and Leaderboards](Rewards-and-Leaderboards) | Referral lifecycle, reward delivery, milestone patterns, bonus points, raffles, and time-bounded `Period` leaderboards. |
| [Network and Domains](Network-and-Domains) | Wildcard DNS and subdomain parsing, signed Velocity relay architecture, cross-server database & Redis sync, and alt-review IP logging. |
| [Commands and Permissions](Commands-and-Permissions) | Every player, admin, menu, and IP-review command, aliases, and all five permission nodes. |
| [Placeholders](Placeholders) | All `%xrefer_...%` PlaceholderAPI placeholders, period variants, and internal `SafeFiller` message placeholders. |
| [Public API](Public-API) | Maven/Gradle coordinates (`net.xalitoria.refer:api`), `XaliReferApi` methods, immutable models, all 7 async Bukkit events, ConditionalEvents recipes, and Folia notes. |
| [Troubleshooting](Troubleshooting) | Diagnosing missing XaliPlaytime, non-completing referrals, claim rejections, domain issues behind TCPShield/proxies, and forwarding secret mismatches. |
