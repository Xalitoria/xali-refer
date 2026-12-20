# XaliRefer

**XaliRefer** is a referral plugin for Paper and Folia with a small Velocity helper. Players share a custom server address built from their username, such as `audizian.xalitoria.com`. When a new player joins using that address and plays long enough, the referral completes: the referrer earns a point, both players are notified, events and webhooks fire, and your configured reward commands run.

"Played long enough" means **active** playtime. Standing in an AFK farm or leaving the game open does not count. [XaliPlaytime](../playtime/README.md) tracks the active time and is required — see [How time is counted](#how-time-is-counted).

**AI assistance:** We use AI to help write code, tests, and docs. A human carefully reviews and tests everything before release.

> [!WARNING]
> **0.x.x versions can break things:** This project is still on a `0.x.x` version and in active development. Configs, commands, APIs, and saved data can change or break between updates, so always back up your server and check the release notes or recent commits before updating.

## Contents

- [Installation](#installation): [Requirements](#requirements), [Modules](#modules),
  [Building and installing](#building-and-installing), [Removal](#removal)
- [How it works](#how-it-works), [How time is counted](#how-time-is-counted)
- [Configuration](#configuration): [Files](#files), [config.yml](#configyml), [Messages](#messages), [Database](#database), [Redis](#redis)
- [Usage](#usage): [Commands](#commands), [The address log and review](#the-address-log-and-review),
  [Permissions](#permissions), [Placeholders](#placeholders), [XaliMenu](#xalimenu)
- [Webhooks](#webhooks): [Outgoing webhooks](#outgoing-webhooks), [Incoming webhooks](#incoming-webhooks)
- [API and ConditionalEvents](#api-and-conditionalevents)
- [Upgrading](#upgrading): [Upgrading from 0.6.0 to 0.7.0](#upgrading-from-060-to-070),
  [Upgrading from the first XaliRefer](#upgrading-from-the-first-xalirefer),
  [From a version that counted the time itself](#from-a-version-that-counted-the-time-itself)
- [Development](#development)
- [See also](#see-also)
- [External resources](#external-resources)
- [License](#license)

## Installation

### Requirements

| Software | Needed | Purpose |
|---|---|---|
| Paper or Folia 26.2+ | Yes | The Minecraft server (requires Java 25). |
| [XaliPlaytime](../playtime/README.md) | Yes | Counts the active time that a referral needs. It enables first and hands the time over through its API. |
| Velocity plugin (`xali-refer-<version>-velocity.jar`) | Behind Velocity | Tells the servers which address a player joined with. Without a proxy, set `proxy.enabled: false` and the server reads it itself. |
| PlaceholderAPI | No | The `%xrefer_...%` placeholders (also used by shipped menus and ConditionalEvents). |
| [XaliMenu](../menu/README.md) | No | Shipped menus (`xalirefer:refer`, `xalirefer:top`), catalogs, actions, conditions, completers, and the `xalirefer:completed` activator. |
| PremiumVanish / SuperVanish | No | Layered vanish visibility for `/refer admin online`, `/refer admin stats`, menus, `%xrefer_online_active%`, and tab completion. Generic `"vanished"` metadata is also respected without either plugin. |
| ConditionalEvents | No | Reacts to XaliRefer's Bukkit events in `net.xalitoria.refer.event.*`, see [API and ConditionalEvents](#api-and-conditionalevents). |

The domain has to reach the server like the main address does: a wildcard DNS record (`*.xalitoria.com`) pointing at the
proxy (or the server) makes every `<name>.xalitoria.com` work.

LuckPerms is not needed anymore. The data is kept in a database of its own, see [Database](#database).

### Modules

| Module | Description |
|---|---|
| `refer/api` | Public Java/Bukkit API (`net.xalitoria.refer.XaliReferApi`) and Bukkit events (`net.xalitoria.refer.event.*`), bundled into the Paper jar. No Kotlin types in public signatures. |
| `refer/paper` | The Paper plugin, `xali-refer-<version>-paper.jar`: referrals, commands, storage (Exposed over SQLite or MariaDB/MySQL), placeholders, XaliMenu hook, Redis sync, authenticated webhooks, and vanish respect. |
| `refer/velocity` | The Velocity plugin, `xali-refer-<version>-velocity.jar`. Sends the address a player used to the server they land on. |
| `refer/common` | What Paper and Velocity share: the channel name and the signed message. No platform API; targets Java 17. |

### Building and installing

```console
user $ ./gradlew :refer:paper:shadowJar :refer:velocity:shadowJar
```

Copy `build/libs/refer/xali-refer-<version>-paper.jar` into each server's `plugins` folder, and the Velocity jar into the
proxy's. The descriptors come from the [Gradle plugin](../xali-gradle/README.md); the `paper { }` and `velocity { }` blocks
are in `refer/build.gradle.kts`.

> [!NOTE]
> Behind Velocity, turn on **modern forwarding** (`player-info-forwarding-mode = "modern"` in `velocity.toml`, and the secret
> in Paper's `config/paper-global.yml`). The proxy signs what it tells the server with that secret, so a client cannot
> claim a referral by sending the message itself.

### Removal

Delete the jars. `plugins/XaliRefer/` and the tables `<prefix>player`, `<prefix>referral`, `<prefix>bonus` and
`<prefix>ip` stay. The addresses in `ip` are personal data: drop that table when the plugin is gone for good.

## How it works

1. The new player connects with `audizian.xalitoria.com`. Velocity reads the address they typed (backend servers normally only see the proxy) and sends it to the server in a signed plugin message (a hidden message between Paper and Velocity). Without a proxy, Paper reads the address directly from the connection.
2. The server checks the address and claims the referral:
   - **Matching the referrer:** Looks up the username before the domain (case-insensitive) among players the server has seen, fires `ReferralClaimEvent`, and saves the referral.
   - **One completion per player:** Each player can complete only one referral.
   - **Lock-in vs switching:** With `referral.lock-in: true` (the default), the player is locked to the first valid referrer they join with and told they cannot switch. With `referral.lock-in: false`, joining with another valid referrer's address before completion switches referrers and resets their referral playtime to `0`.
   - **When a claim is refused:** Self-referrals (warned once per visit and never credited), unknown players who have never joined, or claims arriving after `referral.window`.
   - **Alts:** Allowed. Accounts sharing an IP address are recorded for staff review in [the address log](#the-address-log-and-review).
3. While the referred player plays, XaliPlaytime counts their active time and passes it to XaliRefer, which adds it to the referral in the database.
4. Once they reach `playtime.requirement`, `ReferralCompleteEvent` fires. The referral completes exactly once across all servers sharing the database, `ReferralCompletedEvent` fires, XaliMenu's `xalirefer:completed` activator triggers, your console reward commands run, and Redis/webhooks are notified.

The referrer is notified right away (including across servers when Redis is enabled), or the next time they join if they were offline.

## How time is counted

XaliPlaytime counts it, for every player, and tells this plugin how much a player earned each time it saves, which is every
`counting.save-interval` (a minute by default) and when the player leaves. This plugin adds that to the player's referral, if
they have one that is open, and completes it when the total reaches `playtime.requirement`. What counts as active time (the
AFK threshold, the judging of AFK machines) is XaliPlaytime's to decide: see [How time is counted](../playtime/README.md#how-time-is-counted)
there and its `counting` settings.

Because XaliPlaytime saves on `counting.save-interval`, a referral completes within one save interval after the final required second. Commands and placeholders (`/refer`, `/refer list`, `/refer admin online`, and `%xrefer_*%`) stay live in real time by adding unsaved playtime since the last save.

## Configuration

### Files

| File | Holds |
|---|---|
| `plugins/XaliRefer/config.yml` | Settings, see below. |
| `plugins/XaliRefer/language/<language>.yml` | Every message, written with the defaults on the first start. |
| `plugins/XaliRefer/menus/<name>.conf` | Shipped XaliMenu definitions (`refer.conf`, `top.conf`), written when missing and never overwritten unless reset. |
| `plugins/XaliRefer/xalirefer.db` | The data, with `database.type: sqlite`. |

A YAML file the plugin writes (the configuration, the language) is written with its defaults when it is missing and
**never rewritten after**, so your comments and layout stay. A setting or message that a later version adds takes its default
until you add it yourself; to get a fresh file with everything in it, rename yours and reload.

Times are written like `30s`, `5m`, `2h`, `1d` or `1h 30m`. A wrong value stops the plugin from loading, or from reloading, and
names the setting.

### config.yml

| Key | Default | Meaning |
|---|---|---|
| `debug` | `false` | Log what the plugin does. `/refer admin debug` toggles it. |
| `language` | `en-us` | The file in `language/` that messages are read from. |
| `domain` | `xalitoria.com` | Addresses are `<player>.<domain>`. |
| `referral.window` | `1d` | How long after first joining a player can still be referred. `0s` for no limit. |
| `referral.lock-in` | `true` | Lock a player in to the first valid referrer they join with (alerts them they can't switch). When `false`, joining with another valid referral address before completion switches referrers and resets referral playtime to `0`. |
| `referral.reserved` | `www`, `play`, `mc` | Names that are addresses of the server, not players: `play.xalitoria.com` is no referral and says nothing. Add the ones you use. |
| `playtime.requirement` | `2h` | Active time a referred player needs. What counts as active is set in [XaliPlaytime](../playtime/README.md#configuration). |
| `completion.commands` | empty | Console commands run when a referral completes. `{player}`, `{player_uuid}`, `{referrer}` and `{referrer_uuid}`. |
| `leaderboard.refresh` | `5m` | How often `/refer top`, `position` and the `top_*` placeholders are brought up to date. Must be more than `0s`. |
| `leaderboard.per-page` | `10` | Lines per page of `/refer top`, `/refer list`, and admin listings. |
| `leaderboard.time-zone` | *(empty)* | The clock the calendar periods follow, a time zone such as `Europe/Paris`. Empty is the server's own. See [Periods](#periods). |
| `leaderboard.week-starts-on` | `monday` | The first day of a calendar week: `monday` (ISO 8601), `sunday`... |
| `menu.enabled` | `true` | Enable XaliMenu integration when XaliMenu is installed, see [XaliMenu](#xalimenu). |
| `menu.main` | `xalirefer:refer` | Menu id or name opened by `/refer menu` (and `/refer` when `menu.open-on-root` is true). |
| `menu.top` | `xalirefer:top` | Leaderboard menu id or name opened by `/refer menu top`. |
| `menu.open-on-root` | `false` | When `true` and XaliMenu is installed, `/refer` with no arguments opens the menu instead of printing chat info. |
| `menu.write-menus` | `true` | Write missing default menu files into `plugins/XaliRefer/menus`. Existing files are never overwritten. |
| `log.enabled` | `true` | Keep the address each player joins from, for [`/refer admin log`](#the-address-log-and-review). |
| `database` | | See [Database](#database). |
| `redis` | off | Optional cross-server Redis pub/sub and locale sync (`prefix: xalirefer`), see [Redis](#redis). |
| `webhooks` | off | Optional authenticated `outgoing` and `incoming` HTTP webhooks, see [Webhooks](#webhooks). |
| `proxy.enabled` | `true` | The address comes from the Velocity plugin. `false` reads it from the connection (no proxy). |

**Example.** Give the referrer a month of a rank and some money:

```yaml
completion:
  commands:
    - "lp user {referrer} parent addtemp supporter 30d"
    - "eco give {referrer} 500"
```

### Messages

`language/<language>.yml` uses named, localized placeholders (`SafeFiller` and `LocalizedPlaceholders` in [util](../util/README.md)) and MiniMessage formatting. Any template left empty (`""`) is skipped, and every line in a section shares its placeholders. Clickable page buttons like `<click:run_command:'/{command} {next_page}'>>></click>` work in both headers and footers.

| Section | Templates | Shared placeholders |
|---|---|---|
| `info` | `header`, `address`, `count`, `position`, `pending-count`, `progress`, `referral-done`, `referral-removed`, `no-referral`, optional `footer` | `{player}`, `{address}`, `{total}`, `{referrals}`, `{bonus}`, `{position}`, `{pending}` (`{count}`), `{referrer}`, `{done}`, `{required}`, `{percent}`, `{label}`, `{command}` |
| `top` | `header`, `entry`, `empty`, optional `yours`, optional `footer` | `{period}`, `{period_key}`, `{previous_page}`, `{current_page}`, `{next_page}`, `{last_page}`, `{per_page}`, `{elements}`, `{label}`, `{command}` (plus `{position}`, `{player}`, `{count}`, `{referrals}`, `{bonus}` on `entry` and `yours`) |
| `list`, `online`, `pending`, `log` | `header`, entries, `empty`, optional `footer` | `{previous_page}`, `{current_page}`, `{next_page}`, `{last_page}`, `{per_page}`, `{elements}`, `{label}`, `{command}` (plus `{player}`, `{referrer}`, or `{address}` where relevant) |
| `stats` | `header`, `players`, `referrals`, `online`, `bonus`, optional `footer` | `{players}`, `{total}`, `{referrals_total}`, `{completed}`, `{pending}`, `{removed}`, `{active}`, `{online_total}`, `{bonus}`, `{label}`, `{command}` |

### Database

The `database` section is the one the other Xali plugins use (`DatabaseConfig` in [util](../util/README.md)):

| Key | Default | Meaning |
|---|---|---|
| `database.type` | `sqlite` | `sqlite`, `mariadb` or `mysql`. Use `mariadb` for MariaDB: it has its own driver. |
| `database.table-prefix` | `xalirefer_` | Prepended to every table name: letters, digits and underscores. A new prefix means new, empty tables. |
| `database.sqlite.filename` | `xalirefer.db` | The SQLite file. |
| `database.mysql` | | `host`, `port`, `database`, `username`, `password`, `use-ssl` and `pool-size`. |

Servers that point at one MariaDB/MySQL database share their players and referrals: a player can be referred on one server and
finish on another, and a referral completes once however many servers ask. There are four tables: `player` (names, to find
a referrer by name), `referral` (one row per referred player, with the active time), `bonus` and `ip` (the address log).

### Redis

Redis is an optional fast shared memory server. Turn on `redis.enable: true` (using `com.xalitoria.util:redis`) on every server with the same host and `prefix` to sync across your network:

**File** `plugins/XaliRefer/config.yml`

```yaml
redis:
  enable: true
  host: localhost
  port: 6379
  username: "" # empty when Redis has no ACL users
  password: ""
  ssl: false
  prefix: xalirefer
```

- **Instant cache and leaderboard updates (`<prefix>:events`):** Claims, switches, completions, bonus edits, removals, restores, and resets refresh on every server right away.
- **Instant cross-server completion alerts:** If someone finishes a referral on Survival while their referrer is on Lobby, Lobby notifies the referrer immediately and marks it announced in the database.
- **Shared language files (`<prefix>:messages`):** Synced through a newest-save-wins `VersionedHash` (a version-checked Redis hash) without overwriting local files on disk.

If Redis is temporarily unreachable, the plugin warns once and keeps working against the database and local caches until Redis reconnects.

## Usage

### Commands

`/xalirefer`, also `/refer`, `/xrefer`, `/referral`, `/xreferral`, `/ref`, `/xref`, and `/xalireferral`.

| Command | Effect |
|---|---|
| `/refer` or `/refer info [player]` | Show your referral address, count, leaderboard rank, and own referral progress (or open the menu when `menu.open-on-root: true`). |
| `/refer help` | Show the command help list (includes admin commands for staff). |
| `/refer ip` | Show your shareable referral address. |
| `/refer top [period] [page]` | Who has the most referrals. A [period](#periods) is `day`, `week`, `month`, `year`, `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` or `all` (the default). |
| `/refer list [page]` | Your referrals, and how far each one is. |
| `/refer menu [top]` | Open the referral hub or top referrers menu (requires XaliMenu). |
| `/refer admin online [page]` | Online players currently working on an open referral (respects staff vanish). |
| `/refer admin online all [page]` | All online players who have a referral — open, completed, or removed (respects staff vanish). |
| `/refer admin online by <referrer> [page]` | Online players referred by `<referrer>` (respects staff vanish). |
| `/refer admin pending [page]` | Open/pending referrals across the database, closest to completion first. |
| `/refer admin stats` | Overview of total players seen, completed/pending/removed referrals, visible online referred players, and net bonus points. |
| `/refer admin give\|take <player> [amount]` | Change a player's bonus referrals by a delta. |
| `/refer admin setbonus <player> <amount>` | Set a player's bonus referrals directly (including `0` or negative). |
| `/refer admin set <player> <referrer>` | Manually assign or switch a player's referrer (resets playtime to `0` on switch; refuses self-referrals, completed, or removed referrals). |
| `/refer admin redeem <player>` | Complete a player's referral now. |
| `/refer admin reset <player>` | Permanently delete a player's referral record so they can be referred fresh. |
| `/refer admin list <player> [page]` | A player's referrals. |
| `/refer admin raffle [period]` | Draw a player, with a ticket for every referral they have (all time or a specific [period](#periods)). |
| `/refer admin menus reset [refer\|top]` | Restore shipped XaliMenu files into `plugins/XaliRefer/menus`, backing up previous copies as `.conf.bak`. |
| `/refer admin reload`, `debug` | Reload the files (and rewire menus/Redis/webhooks if changed). Toggle debug logging. |

A bonus can go below zero (`take` more than a player has or `setbonus <player> -1`, to correct a mistake): `give`, `take`,
and `setbonus` answer with the bonus the player has now, `-1` included, and `/refer info` shows it as well. The total that
ranks them and is shown in `count` never goes below `0`.

### The address log and review

Alts are allowed. Every join writes one row for the pair of player and address (their name then, the first and the latest time),
so accounts that share an address can be found, and a person decides whether a referral between them is fair.

| Command | Effect |
|---|---|
| `/refer admin log player <player> [page]` | The addresses a player joined from, and their referral. |
| `/refer admin log alts <player> [page]` | Other accounts that joined from any of those addresses, with the addresses they share. |
| `/refer admin log ip <address> [page]` | The accounts that joined from an address. Quote an IPv6 address: `"::1"`. |
| `/refer admin log remove <player>` | Take the referral of the referred player out of the count. |
| `/refer admin log restore <player>` | Put it back. |

A removed referral does not count for the referrer (`/refer info`, `top`, the placeholders and the raffle), earns no more time and
cannot complete. Restoring puts it back (completing immediately if it already had enough playtime). Commands that ran when it
completed are not undone.

An address is personal data: reading the log needs `xalirefer.log`, and removing or restoring needs `xalirefer.review`.
`log.enabled: false` stops recording (what is logged stays; clear the `ip` table to remove it).

### Permissions

| Permission | Default | Allows |
|---|---|---|
| `xalirefer.use` | everyone | `/refer`, `info`, `ip`, `top`, `list`, and `menu`. |
| `xalirefer.admin` | operators | `/refer admin ...`. |
| `xalirefer.log` | operators | `/refer admin log player\|alts\|ip`, the addresses players joined from. |
| `xalirefer.review` | operators | `/refer admin log remove\|restore`. It also needs `xalirefer.log`. |
| `xalirefer.vanish.bypass` | operators | See vanished staff in `/refer admin online`, `/refer admin stats`, XaliMenu `xalirefer:online`, `%xrefer_online_active%`, and tab completions (in addition to PremiumVanish/SuperVanish `canSee`). |

### Placeholders

With PlaceholderAPI, `%xrefer_...%`. Everything is answered from memory, never blocking on the database:

| Placeholder | Value |
|---|---|
| `address` | `<name>.<domain>`. |
| `referrer` | Name of the player who referred this player; empty when there is none. |
| `referrer_address`, `referrer_ip` | The referrer's address, `<referrer>.<domain>`; empty when there is none. |
| `status` | Player's own referral state: `none`, `open`, `done`, `removed` (empty while loading offline). |
| `count`, `count_referrals`, `count_bonus` | Total, completed referrals in it, and bonus in it. |
| `pending` | Number of referrals of this player that are still playing toward completion. |
| `online_active` | Number of visible online players currently working on an open referral (respects staff vanish for the requesting player; hides vanished when no player is supplied). |
| `position`, `position_<period>` | Place on the leaderboard of all time, or of a [period](#periods): `position_week`; empty when not on it. |
| `count_<period>` | The referrals the player completed in a [period](#periods): `count_month`, `count_rolling_week`. `0` when none. A bonus is not in it. |
| `playtime`, `playtime_formatted` | Active seconds counted for the player's own referral, and in words, up to `playtime.requirement`. |
| `required`, `required_formatted` | Active seconds a referral needs. |
| `progress` | Percent of the requirement done; `0` when not referred or removed, `100` when complete. |
| `top_<n>_name`, `top_<n>_count`, `top_<n>_position` | Place `n` of the leaderboard, from 1. |
| `top_<period>_<n>_...` | The same for a period: `top_week_1_name`, `top_rolling_month_3_count`. |

#### Periods

Every leaderboard is over one period of the server's clock, which is its time zone (or `leaderboard.time-zone`) and `leaderboard.week-starts-on`.

| Period | Is |
|---|---|
| `day`, `week`, `month`, `year` | The **calendar** day, week, month and year the server is in now. They start over at midnight, on the first day of the week, on the 1st and on January 1. |
| `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` | The **rolling** last 24 hours, 7 days, 30 days and 365 days, ending now. |
| `all` | Everything, bonus referrals included. |

### XaliMenu

When XaliMenu is installed and `menu.enabled: true`, XaliRefer registers `plugins/XaliRefer/menus` under namespace
`xalirefer` (`xalirefer:refer`, `xalirefer:top`) and exposes:

- **Catalogs**:
  - `xalirefer:referrals`: the viewer's own referrals from memory (`{name}`, `{uuid}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}`, `{online}` respecting vanish).
  - `xalirefer:top` (setting `period`, default `all`): leaderboard entries (`{position}`, `{name}`, `{uuid}`, `{count}`, `{referrals}`, `{bonus}`).
  - `xalirefer:online` (setting `include-all`, default `false`): online referred players visible to the viewer (`{name}`, `{uuid}`, `{referrer}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}`).
- **Actions**:
  - `xalirefer:share`: sends the player a clickable copy-to-clipboard referral IP message in chat.
  - `xalirefer:open` (`target = "main"|"top"`): opens the configured main or top menu.
- **Conditions**:
  - `xalirefer:has_referrer` (`state = "any"|"open"|"done"`).
  - `xalirefer:min_referrals` (`amount = 1`, `period = "all"`).
- **Completer**: `xalirefer:periods` (usable as `@xalirefer:periods` in custom menu commands).
- **Activator**: `xalirefer:completed` (`role = "referrer"|"referred"|"any"`), with values `role`, `player`, `player_uuid`, `referrer`, `referrer_uuid`, `total`.

Edit `plugins/XaliRefer/menus/*.conf` freely and run `/xmenu reload`; existing files are never overwritten unless you run `/refer admin menus reset [refer|top]` (which backs up your copy as `.conf.bak`).

```hocon
items {
  share-ip {
    material = "paper"
    slot = 13
    name = "&dShare Your Referral IP"
    lore = ["&7Address: &f%xrefer_address%"]
    click.any.actions = [{ type = "xalirefer:share" }]
  }
}
```

## Webhooks

### Outgoing webhooks

Set `webhooks.outgoing.enabled: true` and point `webhooks.outgoing.url` at an `https://` endpoint (use `http://` only with `allow-insecure-http: true`):

**File** `plugins/XaliRefer/config.yml`

```yaml
webhooks:
  outgoing:
    enabled: true
    url: https://example.com/webhooks/refer
    allow-insecure-http: false
    format: json               # json or discord
    events: []                 # empty = all events
    timeout-seconds: 10
    max-retries: 3
    auth:
      type: hmac-sha256        # none, bearer, header, basic, hmac-sha256
      secret: change-me
```

- **Formats:** `json` (structured `WebhookPayload`) or `discord` (colored Discord embeds).
- **Authentication (`webhooks.outgoing.auth.type`):** `none`, `bearer`, `header`, `basic`, or `hmac-sha256` (a secret tamper-proof stamp sent in `X-XaliRefer-Timestamp` and `X-XaliRefer-Signature: sha256=<hex>` over `<timestamp>.<body>`).
- **Event filter (`webhooks.outgoing.events`, empty sends all):** `referral_claimed`, `referral_switched`, `referral_completed`, `referral_removed`, `referral_restored`, `referral_reset`, `bonus_changed`, `raffle_drawn`.
- **Reliability:** Bounded background queue, automatic backoff on `5xx`/network errors, and HTTP `429 Retry-After` cooldowns when a receiver asks it to slow down.

### Incoming webhooks

Set `webhooks.incoming.enabled: true` to start a small built-in HTTP server (default `127.0.0.1:8194`). `auth.type: none` or blank credentials are **refused** so an open server is never exposed.

For `hmac-sha256`, compute `HMAC-SHA256(secret, "<timestamp>.v1\n<METHOD>\n<raw-path-and-query>\n<body>")` and send `X-XaliRefer-Timestamp` and `X-XaliRefer-Signature: sha256=<hex>`. Requests are checked in timing-safe (constant-time) comparison and deduplicated to block replay attacks.

Example string to sign for a `GET` request (note the trailing newline for an empty body):

```text
1735689600000.v1
GET
/refer/profile?player=Steve

```

| Endpoint | Method | Auth | Description |
|---|---|---|---|
| `/health` | `GET` | No | Health check (`{"ok":true,"status":"ok"}`). |
| `/refer/profile?player=<name\|uuid>` | `GET` | Yes | Player standing, rank, address, pending count, and referral info. |
| `/refer/online?all=true\|false` | `GET` | Yes | Online players currently associated with referrals. |
| `/refer/leaderboard?period=all&limit=10` | `GET` | Yes | Top referrers for any period (limit 1–100). |
| `/refer/stats` | `GET` | Yes | Aggregate server referral statistics. |
| `/refer/action` | `POST` | Yes | Execute JSON action: `give_bonus`, `take_bonus`, `set_bonus`, `redeem`, `set_referrer`, `remove`, `restore`, `reset`. |

Example `curl` request (bearer auth):

```console
user $ curl -X POST "http://127.0.0.1:8194/refer/action" \
  -H "Authorization: Bearer my-secret-token" \
  -H "Content-Type: application/json" \
  -d '{"action":"give_bonus","player":"Steve","amount":1}'
```

## API and ConditionalEvents

Other Paper plugins can obtain `XaliReferApi.get()` (from Bukkit's `ServicesManager`) or listen to asynchronous Bukkit
events in `net.xalitoria.refer.event.*`:

All 6 cancelable events also expose `getCancelReason()` and `setCancelReason(String)`.

| Event | Cancelable | Key getters |
|---|---|---|
| `ReferralClaimEvent` | Yes | `getPlayer()`, `getPlayerUuid()`, `getPlayerName()`, `getReferrerUuid()`, `getReferrerName()`, `getPreviousReferrerUuid()`, `getPreviousReferrerName()`, `getHost()`, `isSwitch()`, `getSource()` |
| `ReferralCompleteEvent` | Yes | `getPlayer()`, `getReferredPlayer()`, `getReferrerPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getPlaytimeMillis()`, `getSource()` |
| `ReferralCompletedEvent` | No | Same as above plus `getReferrerTotal()` |
| `ReferralRemoveEvent` | Yes | `getPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getRemovedBy()` |
| `ReferralRestoreEvent` | Yes | `getPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()` |
| `ReferralResetEvent` | Yes | `getPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getResetBy()` |
| `ReferralBonusChangeEvent` | Yes | `getPlayer()`, `getPlayerUuid()`, `getPlayerName()`, `getOldBonus()`, `getNewBonus()`, `getDelta()`, `getSource()` |

Every concrete event exposes `getPlayer()` and static `getHandlerList()` for direct use with **ConditionalEvents** (`type: custom`):

```yaml
Events:
  referral_milestone_reward:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralCompletedEvent
      player_variable: getReferrerPlayer()
      variables_to_capture:
        - "%referred%;getReferredName()"
        - "%referrer%;getReferrerName()"
        - "%total%;getReferrerTotal()"
    conditions:
      - "%total% == 5"
    actions:
      default:
        - "console_command: broadcast &d%referrer% &fjust hit &d5 referrals&f thanks to &d%referred%&f!"

  block_referral_without_permission:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralClaimEvent
      player_variable: getPlayer()
      variables_to_capture:
        - "%referrer%;getReferrerName()"
    conditions:
      - "%player_has_permission_server.norefer% == yes"
    actions:
      default:
        - "cancel_event: true"
        - "message: &cYou cannot claim a referral right now."
```

## Upgrading

### Upgrading from 0.6.0 to 0.7.0

Database tables are 100% compatible — no SQL migration is required. Because XaliRefer never overwrites existing YAML files,
follow these optional steps if you want to adopt the new 0.7.0 features:

1. **Replace both jars:** Install `xali-refer-<version>-paper.jar` on Paper/Folia servers and `xali-refer-<version>-velocity.jar` on Velocity.
2. **Permissions (optional):** Grant `xalirefer.vanish.bypass` to senior staff who should see vanished players in `/refer admin online`, `/refer admin stats`, `%xrefer_online_active%`, and tab completions (PremiumVanish/SuperVanish `canSee` permissions already work automatically).
3. **Config (`plugins/XaliRefer/config.yml`):** Existing files load cleanly with defaults (`menu.enabled: true`, `menu.open-on-root: false`, `redis.enable: false`, `webhooks.*.enabled: false`). Add `menu`, `redis`, or `webhooks` blocks only if you want to customize or enable them (or rename `config.yml` and reload to inspect all commented defaults).
4. **Language (`plugins/XaliRefer/language/en-us.yml`):** `0.7.0`+ updates the language schema to match XaliPlaytime:
   - **Named placeholders:** Uses `{player}`, `{referrer}`, `{count|number}`, and `{count|plural:...,...}` instead of `{0}`/`{1}`.
   - **Modular sections:** Adds `help`, `top`, `list`, `periods`, `online`, `pending`, and `stats` with optional `footer` lines.
   - **Interactive chat:** Adds clickable page buttons (`{command}`, `{previous_page}`, `{next_page}`) plus click-to-copy tags on `info.address` and `info.address-copy`.
   - **Clean YAML:** Uses kebab-case keys and backslash-free formatting.
   - **How to update:** Back up and delete or rename `language/en-us.yml`, then run `/refer admin reload` to generate a fresh file (or update your existing keys by hand).
5. **XaliMenu (optional):** If XaliMenu is installed, `plugins/XaliRefer/menus/refer.conf` and `top.conf` are written automatically on first start. Set `menu.open-on-root: true` if you want `/refer` to open the menu directly instead of chat info.

### Upgrading from the first XaliRefer

The first version (Spigot and Velocity, LuckPerms) stored counts in LuckPerms meta and was never finished. Nothing is carried
over: this version has its own tables, and no longer needs LuckPerms, Plan or the CMI-style AFK code. The old `settings.yml`
and `messages.yml` are not read; `config.yml` and `language/en-us.yml` replace them.

### From a version that counted the time itself

Earlier versions tracked playtime inside XaliRefer itself. Playtime tracking now lives in **XaliPlaytime**, so you must install XaliPlaytime too (XaliRefer will not enable without it). The old `playtime.afk-threshold`, `check-interval`, `save-interval`, and `machines.*` keys in `config.yml` are ignored—configure them under `counting` in XaliPlaytime instead. Any playtime a referral already earned stays intact, and `/xaliplaytime admin save` replaces the old `/refer admin save`.

## Development

### Source layout

| Where | Holds |
|---|---|
| `refer/api` (`net.xalitoria.refer`, `net.xalitoria.refer.event`) | `XaliReferApi`, immutable snapshot models, and 7 Bukkit/ConditionalEvents events. Java/Bukkit types only. |
| `refer/common` (`com.xalitoria.refer.protocol`) | `Protocol.kt`: the channel name and the signed message the proxy sends. No platform API; targets Java 17. |
| `refer/velocity` | `XaliRefer.kt`: reads the host a player typed and sends it, signed, to the server they land on (using `util/velocity`'s `forwardingSecret`). |
| `refer/paper` `XaliRefer.kt`, `ReferRuntime.kt` | Composition root and testable runtime contract. |
| `api`, `command`, `listener`, `proxy` | `ReferApiImpl`, `ReferCommand` (Brigadier, Minecraft's command system), `PlayerListener`, `ProxyLink`. |
| `external` | Optional plugin hooks: `ReferExpansion` (PlaceholderAPI), `MenuHook` & `ShippedMenus` (XaliMenu), `VanishHook` (PremiumVanish/SuperVanish), `ConditionalEventsHook`. |
| `redis`, `webhook` | `RedisSync` (`com.xalitoria.util:redis`), `WebhookDispatcher`, `IncomingWebhookServer`, and `WebhookAuth`. |
| `service/ReferralService.kt` | Referral rules, reactive `StateFlow`/`SharedFlow`, vanish-safe online queries, event dispatch, and caches. |
| `data/config`, `data/db`, `data/model` | `MainConfig`, `MessageConfig`, Exposed tables and repositories, and model classes. |

### Testing

```console
user $ scripts/xali test refer
```

| Test | Shows |
|---|---|
| `AddonSurface` (`refer/api`) | Zero Kotlin types in public/protected API signatures, no interface `$DefaultImpls`, and every concrete event exposes static `getHandlerList()` and `getPlayer()` for ConditionalEvents. |
| `ProtocolSigning` (`refer/common`) | A forged, unsigned or altered message is refused. |
| `ProxyRelayTest` (`refer/velocity`) | Velocity plugin reads forwarding secret via `util/velocity`, relays signed host on initial join only, and blocks client channel messages. |
| `CommandAndServiceTest` (`refer/paper`) | End-to-end Brigadier tests of every player & admin command, tab completions, permissions, staff vanish respect, Bukkit events & ConditionalEvents cancellation, reactive Flows, PlaceholderAPI, `ReferApiImpl`, and Redis remote events against SQLite. |
| `WebhookTest` (`refer/paper`) | Bearer/Header/Basic/HMAC-SHA256 auth, outgoing JSON/Discord delivery, event filtering, 5xx/429 `Retry-After` retries, incoming HTTP endpoints, auth refusal, and stalled-body timeouts. |
| `ShippedMenusTest` (`refer/paper`) | Shipped `.conf` menus use valid 9-column `matrix` syntax and `xalirefer:*` catalogs; write preserves admin edits and reset creates `.conf.bak`. |
| `ReferralStore` (`refer/paper`) | Referral rules against SQLite: lock-in/switching, self-referral prevention, playtime addition, single completion, standings, period leaderboards, batched `infos`, `pending`, `setBonusAndStanding`, `deleteReferral`, `stats`, removing and restoring. |
| `AddressLog` (`refer/paper`) | Address log against SQLite: one row per player and address, alts across shared addresses, IPv6 spelling. |
| `ReferralAddress` (`refer/paper`) | Subdomain parsing, placeholder progress and referrer formatting, and weighted raffle draw. |
| `ConfigFile` (`refer/paper`) | Defaults (including menu, redis, webhooks), validation errors, backslash-free YAML round-trip, clickable MiniMessage pagination & copy events, and kebab-case enforcement across all config and message keys. |

## See also

- [Public API Wiki](wiki/Public-API.md) — `XaliReferApi` and async referral event examples
- [util](../util/README.md) — `DatabaseConfig`, `RedisLink`, `Pager`, `ForwardingSecret`, messages, and YAML files
- [Gradle plugin](../xali-gradle/README.md) — descriptors and loaders
- [Root README](../README.md) — the workspace
- [XaliPlaytime](../playtime/README.md) — counts the time a referral needs
- [XaliMenu](../menu/README.md) — menus, catalogs, actions, conditions, and activators
- [XaliRedeem](../redeem/README.md) — hand out a voucher when a referral completes

## External resources

- [Velocity modern forwarding](https://docs.papermc.io/velocity/player-information-forwarding) — the secret the proxy signs with
- [PlaceholderAPI](https://wiki.placeholderapi.com/) — the placeholders
- [ConditionalEvents](https://ajneb97.gitbook.io/conditionalevents/) — custom Bukkit event automation

## License

Copyright (C) 2026 Xalitoria. Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`), see [`LICENSE`](LICENSE). The `api` module is licensed under the **Mozilla Public License Version 2.0** (`MPL-2.0`), see [`api/LICENSE`](api/LICENSE).
