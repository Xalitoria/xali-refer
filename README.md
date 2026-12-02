# XaliRefer

**XaliRefer** is a referral system for Paper and Folia with a small Velocity plugin. A player shares an address made of their
name, such as `audizian.xalitoria.com`. A new player who joins with it is referred by them, and once the new player has
played long enough the referral is complete: the referrer gets a point, both are told, and the commands you configure run
(a reward, say).

"Played long enough" means **active** time. A player who stands in a farm or leaves the game open does not earn it. The
time is counted by [XaliPlaytime](../playtime/README.md), which this plugin needs, see [How time is counted](#how-time-is-counted).

## Contents

- [Installation](#installation): [Requirements](#requirements), [Modules](#modules),
  [Building and installing](#building-and-installing), [Removal](#removal)
- [How it works](#how-it-works), [How time is counted](#how-time-is-counted)
- [Configuration](#configuration): [Files](#files), [config.yml](#configyml), [Database](#database)
- [Usage](#usage): [Commands](#commands), [The address log and review](#the-address-log-and-review),
  [Permissions](#permissions), [Placeholders](#placeholders)
- [Upgrading from the first XaliRefer](#upgrading-from-the-first-xalirefer), [From a version that counted the time itself](#from-a-version-that-counted-the-time-itself)
- [Development](#development)
- [See also](#see-also)

## Installation

### Requirements

| Plugin | Needed | Purpose |
|---|---|---|
| [XaliPlaytime](../playtime/README.md) | Yes | Counts the active time that a referral needs. It enables first and hands the time over through its API. |
| Velocity plugin (`xali-refer-<version>-velocity.jar`) | Behind Velocity | Tells the servers which address a player joined with. Without a proxy, set `proxy.enabled: false` and the server reads it itself. |
| PlaceholderAPI | No | The `%xrefer_...%` placeholders. |

The domain has to reach the server like the main address does: a wildcard DNS record (`*.xalitoria.com`) pointing at the
proxy (or the server) makes every `<name>.xalitoria.com` work.

LuckPerms is not needed any more. The data is kept in a database of its own, see [Database](#database).

### Modules

| Module | Description |
|---|---|
| `refer/paper` | The Paper plugin, `xali-refer-<version>-paper.jar`: the referrals, commands, storage (Exposed over SQLite or MariaDB/MySQL) and the placeholders. |
| `refer/velocity` | The Velocity plugin, `xali-refer-<version>-velocity.jar`. Sends the address a player used to the server they land on. |
| `refer/common` | What both share: the channel name and the signed message. No platform API; targets Java 17. |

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

1. The new player connects with `audizian.xalitoria.com`. Velocity knows the address they typed (a server behind it sees only
   the proxy's), and sends it, signed, to the server they land on. Without a proxy the server takes it from the connection.
2. The server finds the player the first part of the address names (case does not matter) among the players it has seen
   (or, for one who last played before the plugin was installed, that the server remembers), and records the referral. A player can only **complete one referral**. With `referral.lock-in: true` (the default), they are locked in to the first valid referrer they join with and told they can't switch; with `referral.lock-in: false`, joining with another valid referrer's address before completion switches to that referrer and overwrites their existing referral playtime with `0`. It is refused when the referrer
   is the player themselves (they are told so, once per visit to the network, and can never earn time on their own referral), is unknown (has never logged in before), or when a new claim arrives after `referral.window`.
   Alts are allowed: accounts that share an address are logged for a person to review (see [the address log](#the-address-log-and-review)).
3. While the referred player plays, XaliPlaytime counts their active time and hands it over; it is added to the referral in the database.
4. At `playtime.requirement` the referral is complete, exactly once even if several servers share the database.

The referrer is told when it happens, or the next time they join if they were away.

## How time is counted

XaliPlaytime counts it, for every player, and tells this plugin how much a player earned each time it saves, which is every
`counting.save-interval` (a minute by default) and when the player leaves. This plugin adds that to the player's referral, if
they have one that is open, and completes it when the total reaches `playtime.requirement`. What counts as active time (the
AFK threshold, the judging of AFK machines) is XaliPlaytime's to decide: see [How time is counted](../playtime/README.md#how-time-is-counted)
there and its `counting` settings.

So a referral completes up to one `save-interval` after the last needed second. What a player is shown (`/refer`,
`/refer list`, the placeholders) is better than that: it adds the time that has been earned since the last save, counted from the
saved timestamps at the moment of asking, so it moves while they play and does not wait for a save. That is the most the
player will have: time that XaliPlaytime later finds to come from a machine is taken off again.

## Configuration

### Files

| File | Holds |
|---|---|
| `plugins/XaliRefer/config.yml` | Settings, see below. |
| `plugins/XaliRefer/language/<language>.yml` | Every message, written with the defaults on the first start. |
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
| `leaderboard.refresh` | `5m` | How often `/refer top`, `position` and the `top_*` placeholders are brought up to date. |
| `leaderboard.per-page` | `10` | Lines per page of `/refer top` and `/refer list`. |
| `leaderboard.time-zone` | *(empty)* | The clock the calendar periods follow, a time zone such as `Europe/Paris`. Empty is the server's own. See [Periods](#periods). |
| `leaderboard.week-starts-on` | `monday` | The first day of a calendar week: `monday` (ISO 8601, the week number calendars show), `sunday`... |
| `log.enabled` | `true` | Keep the address each player joins from, for [`/refer admin log`](#the-address-log-and-review). |
| `proxy.enabled` | `true` | The address comes from the Velocity plugin. `false` reads it from the connection (no proxy). |
| `database` | | See [Database](#database). |

**Example.** Give the referrer a month of a rank and some money:

```yaml
completion:
  commands:
    - "lp user {referrer} parent addtemp supporter 30d"
    - "eco give {referrer} 500"
```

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

## Usage

### Commands

`/xalirefer`, also `/refer`, `/xrefer`, `/referral`, `/xreferral`, `/ref`, `/xref` and `/xalireferral`.

| Command | Effect |
|---|---|
| `/refer` or `/refer info [player]` | The address, referrals, place on the leaderboard and, for yourself, how far your own referral is. |
| `/refer ip` | The address to share. |
| `/refer top [period] [page]` | Who has the most referrals. A [period](#periods) is `day`, `week`, `month`, `year`, `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` or `all` (the default). |
| `/refer list [page]` | Your referrals, and how far each one is. |
| `/refer admin give\|take <player> [amount]` | Change a player's bonus referrals. |
| `/refer admin redeem <player>` | Complete a player's referral now. |
| `/refer admin list <player> [page]` | A player's referrals. |
| `/refer admin raffle` | Draw a player, with a ticket for every referral they have. |
| `/refer admin reload`, `debug` | Reload the files. Toggle debug logging. |

A bonus can go below zero (`take` more than a player has, to correct a mistake): `give` and `take` answer with the bonus the
player has now, `-1` included, and `/refer info` shows it as well. The total that ranks them and is shown in `count` never goes
below 0.

### The address log and review

Alts are allowed. Every join writes one row for the pair of player and address (their name then, the first and the latest time),
so accounts that share an address can be found, and a person decides whether a referral between them is fair. The playtime and
the time a referral was completed are the referral's, so they are shown for referred accounts and read "not referred" for the rest.

| Command | Effect |
|---|---|
| `/refer admin log player <player> [page]` | The addresses a player joined from, and their referral. |
| `/refer admin log alts <player> [page]` | Other accounts that joined from any of those addresses, with the addresses they share. |
| `/refer admin log ip <address> [page]` | The accounts that joined from an address. Quote an IPv6 address: `"::1"`. |
| `/refer admin log remove <player>` | Take the referral of the referred player out of the count. |
| `/refer admin log restore <player>` | Put it back. |

A removed referral does not count for the referrer (`/refer info`, `top`, the placeholders and the raffle), earns no more time and
cannot complete, and a player is not told when it is removed other than by `/refer info` and `/refer list` saying it is not
counted. This works the same on one that was complete. The log shows who removed it and when. Restoring puts it back: one
that had not completed carries on from the time it had (and completes at once if that was enough), and a complete one counts again.
Commands that ran when it completed are not undone.

An address is personal data: reading the log needs `xalirefer.log`, and removing or restoring needs `xalirefer.review`.
`log.enabled: false` stops recording (what is logged stays; clear the `ip` table to remove it). A player who uses their
own address is told "You can't use your own referral." once when they join the network.

### Permissions

| Permission | Default | Allows |
|---|---|---|
| `xalirefer.use` | everyone | The commands that show a player their referrals. |
| `xalirefer.admin` | operators | `/refer admin ...`. |
| `xalirefer.log` | operators | `/refer admin log player\|alts\|ip`, the addresses players joined from. |
| `xalirefer.review` | operators | `/refer admin log remove\|restore`. It also needs `xalirefer.log`. |

### Placeholders

With PlaceholderAPI, `%xrefer_...%`. Everything is answered from memory, never blocking on the database:

- `position`, `top_*` and the placeholders of a [period](#periods) come from the leaderboards as of their last refresh (`leaderboard.refresh`),
  and the calendar ones start over at midnight.
- `count`, `count_referrals` and `count_bonus` come from a per-player standing cache rather than the leaderboard: loaded on join,
  updated immediately on local changes (`/refer admin give|take`, referral completion, remove/restore), and refreshed in the
  background once 15 seconds old while asked for (falling back to the leaderboard snapshot or `0` while an uncached player's
  first read is under way). This keeps bonus referrals in `count` right away and keeps `count_referrals` and `count_bonus`
  accurate even when a negative bonus brings the total to `0`.
- `playtime`, `playtime_formatted`, `progress`, `referrer`, `referrer_address` and `referrer_ip` are loaded on join (adding live
  pending playtime from XaliPlaytime for online players), updated immediately on local changes, and refreshed in the background
  once 15 seconds old while asked for. For a player who is not online, the first request answers with nothing until that first
  read finishes. Unused offline entries are dropped after ten minutes.

| Placeholder | Value |
|---|---|
| `address` | `<name>.<domain>`. |
| `referrer` | Name of the player who referred this player; empty when there is none. |
| `referrer_address`, `referrer_ip` | The referrer's address, `<referrer>.<domain>`; empty when there is none. |
| `count`, `count_referrals`, `count_bonus` | Total, completed referrals in it, and bonus in it. |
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
| `day`, `week`, `month`, `year` | The **calendar** day, week, month and year the server is in now: the 25th week or the year 2026. They start over at midnight, on the first day of the week, on the 1st and on January 1, and a day is 23 or 25 hours long where the clocks change. |
| `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` | The **rolling** last 24 hours, 7 days, 30 days and 365 days, ending now. |
| `all` | Everything, bonus referrals included. |

A referral counts in the period in which it was **completed**: the time is kept in the `referral` table (`redeemed`, milliseconds since the epoch)
and a period's board counts the completed, not removed referrals whose time is inside it, so nothing is ever reset. A bonus an admin gave has
no time, since it corrects the total, so it is only in the board of all time.

## Upgrading from the first XaliRefer

The first version (Spigot and Velocity, LuckPerms) stored counts in LuckPerms meta and was never finished. Nothing is carried
over: this version has its own tables, and no longer needs LuckPerms, Plan or the CMI-style AFK code. The old `settings.yml`
and `messages.yml` are not read; `config.yml` and `language/en-us.yml` replace them.

### From a version that counted the time itself

Earlier versions counted the time in this plugin. It is XaliPlaytime's now, so install that too: the plugin does not enable without
it. `playtime.afk-threshold`, `check-interval`, `save-interval` and `machines.*` are gone from `config.yml` (they are
ignored, and not written again): set the same in XaliPlaytime's `counting` section. The time a referral has already earned is kept.
`/refer admin save` is gone with them; `/xaliplaytime admin save` writes the time of the players online, and passes it on.

## Development

### Source layout

| Where | Holds |
|---|---|
| `refer/common` (`com.xalitoria.refer.protocol`) | `Protocol.kt`: the channel name and the signed message the proxy sends. No platform API; targets Java 17. |
| `refer/velocity` | `XaliRefer.kt`: reads the host a player typed and sends it, signed, to the server they land on. |
| `refer/paper` `XaliRefer.kt` | The composition root: wires everything in `onEnable`. |
| `command`, `listener`, `external` | `ReferCommand` (Brigadier), `PlayerListener`, and `ReferExpansion` (PlaceholderAPI, touched only when it is installed). |
| `service/ReferralService.kt` | The referral rules: refer once, complete once, remove and restore. It takes the time XaliPlaytime counts (`credit`) and shows progress with the time not yet handed over (`progress`). |
| `proxy/ProxyLink.kt` | The server end of the proxy channel: verifies the signature and hands the address on. |
| `data/config`, `data/db`, `data/model` | `MainConfig` and `MessageConfig`, the Exposed tables and repositories, and the model classes. |

### Testing

```console
user $ ./gradlew :refer:paper:test :refer:common:test
```

| Test | Shows |
|---|---|
| `ReferralStore` | The referral rules against SQLite: lock-in and switching (overwriting playtime), self-referral prevention, time added in the database, completed once, bonus + referral standings (including negative bonus), the leaderboard and the boards of the calendar and rolling periods (by the time a referral was completed, without bonus), removing and restoring. |
| `AddressLog` | The address log against SQLite: one row per player and address, alts across shared addresses, IPv6 spelling. |
| `ReferralAddress` | Reading a name out of an address, placeholder progress and referrer formatting, and the raffle. |
| `ConfigFile` | The defaults, wrong times and the written file. |
| `ProtocolSigning` (common) | A forged, unsigned or altered message is refused. |

The time rules are not here any more: they are in XaliPlaytime, where `PlaytimeRules` tests them with a hand-driven clock.

**Adding a setting**

1. Add the field, with a default, to `MainConfig` (or the message to `MessageConfig`). Times are read with `parseDuration`
   so a wrong value names the setting.
2. Use it where it matters, and add a case to `ConfigFile` for the default and for a wrong value.
3. Add a row to [config.yml](#configyml).

**Adding a table or column**

1. Add it to the table object in `data/db/tables`; Exposed's `MigrationUtils` creates what is missing at start.
2. Keep the table name `<prefix><name>` through `DatabaseManager.tableName`, and read and write it only from a repository.
3. Test it against SQLite in `ReferralStore` or `AddressLog`.

**Trying it on a server**

Run `./gradlew :refer:paper:runServer` (the shared Folia server in `run/folia`, see [Dev servers](../README.md#dev-servers)),
and `:refer:velocity:runProxy` for the proxy with modern forwarding on; XaliPlaytime has to be installed next to it. Checked live
with bots on Folia: a referred bot that plays sees its progress move and completes the referral.

## See also

- [util](../util/README.md) — `DatabaseConfig`, messages and YAML files
- [Gradle plugin](../xali-gradle/README.md) — descriptors and loaders
- [Root README](../README.md) — the workspace
- [XaliPlaytime](../playtime/README.md) — counts the time a referral needs
- [XaliRedeem](../redeem/README.md) — hand out a voucher when a referral completes

## External resources

- [Velocity modern forwarding](https://docs.papermc.io/velocity/player-information-forwarding) — the secret the proxy signs with
- [PlaceholderAPI](https://wiki.placeholderapi.com/) — the placeholders
