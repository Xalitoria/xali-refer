# Installation

This guide covers installing **XaliRefer** on standalone Paper/Folia servers and multi-server Velocity networks, configuring shared storage, and building jars from source.

## Requirements

| Component | Requirement | Notes |
|---|---|---|
| **Server** | Paper or Folia `26.x` (API `26.2+`) | Fully Folia-safe; loads at `POSTWORLD`. |
| **Java** | Java `25` | Required for Paper/Folia `26.x` plugins (`refer/common` targets Java `17`). |
| **Proxy** *(optional)* | Velocity `4.x` | Required only when running a multi-server network with `proxy.enabled: true`. |
| **Hard dependency** | [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki) | Must be installed and enabled on every Paper/Folia server running XaliRefer. |
| **DNS** | Wildcard record (`*.example.com`) | Routes `<player>.<domain>` to your proxy or server. See [Network and Domains](Network-and-Domains#dns-setup). |
| **Soft dependencies** | PlaceholderAPI, XaliMenu, PremiumVanish / SuperVanish, ConditionalEvents | Automatically detected on startup when present. |

> [!IMPORTANT]
> LuckPerms is **not** required. XaliRefer stores all player, referral, bonus, and IP-review records in its own SQLite or MariaDB/MySQL database.

## Installing on Paper or Folia

1. Download or build `xali-refer-<version>-paper.jar` (current release: `0.7.3`) and place it in each backend server's `plugins/` folder alongside **XaliPlaytime**.
2. Start the server once to generate the default files under `plugins/XaliRefer/`:
   - `config.yml` — main plugin configuration
   - `language/en-us.yml` — customizable messages and duration words
   - `menus/refer.conf` & `menus/top.conf` — written automatically when XaliMenu is installed and `menu.write-menus: true`
   - `xalirefer.db` — created when `database.type: sqlite`
3. Open `plugins/XaliRefer/config.yml` and set `domain` to your server's base domain (for example, `example.com`).
4. If you are **not** behind Velocity, set `proxy.enabled: false` so Paper reads the join hostname directly from `AsyncPlayerPreLoginEvent`.
5. Run `/refer admin reload` (or restart after changing `database` or `proxy.enabled`).

## Installing on Velocity

A server behind Velocity only sees the proxy's address on incoming connections, not the hostname the player typed. The Velocity companion plugin captures `player.virtualHost` on initial join and relays it over a signed plugin channel (`xalirefer:main`).

1. Place `xali-refer-<version>-velocity.jar` in Velocity's `plugins/` directory.
2. Enable **modern forwarding** in Velocity's `velocity.toml`:
   ```toml
   player-info-forwarding-mode = "modern"
   forwarding-secret-file = "forwarding.secret"
   ```
3. Configure the exact same secret in each backend Paper/Folia server's `config/paper-global.yml`:
   ```yaml
   proxies:
     velocity:
       enabled: true
       online-mode: true
       secret: "your-shared-secret"
   ```
4. Keep `proxy.enabled: true` (the default) in every backend server's `plugins/XaliRefer/config.yml`.
5. Restart Velocity and the backend servers. On startup, Paper logs:
   `Velocity forwarding found: referral addresses are read from the proxy plugin`
   and Velocity logs:
   `XaliRefer relay ready on xalirefer:main`.

### How the forwarding secret is discovered

Neither side requires duplicating the secret inside XaliRefer's own config:

- **Velocity** checks the `VELOCITY_FORWARDING_SECRET` environment variable first. If unset or blank, it reads `forwarding-secret-file` from `velocity.toml` (falling back to `forwarding.secret` in the proxy root directory).
- **Paper / Folia** reads `proxies.velocity.secret` from `config/paper-global.yml` when `proxies.velocity.enabled` is `true`.

> [!WARNING]
> Because `SignedFrames` verifies a timestamp within **60 seconds** in either direction, keep system clocks synchronized (via NTP) between the Velocity proxy and every backend server.

## Database setup

By default, XaliRefer uses a local SQLite database (`plugins/XaliRefer/xalirefer.db`), which is suitable for a single server.

For a multi-server network, point every backend server at the same **MariaDB** or **MySQL** database in `plugins/XaliRefer/config.yml`:

```yaml
database:
  type: mariadb
  table-prefix: xalirefer_
  mysql:
    host: 127.0.0.1
    port: 3306
    database: xalirefer
    username: xalirefer
    password: "strong-password"
    use-ssl: false
    pool-size: 10
```

> [!TIP]
> Always set `database.type: mariadb` when connecting to MariaDB. The MySQL Connector/J driver queries `INFORMATION_SCHEMA` metadata that MariaDB 11+ does not expose and fails during schema migration.

XaliRefer automatically creates and migrates four tables on startup:

| Table | Purpose |
|---|---|
| `<prefix>player` | Seen players (UUID, latest name, lowercase name index, first/last seen timestamps). |
| `<prefix>referral` | One row per referred player: referrer UUID, creation time, active playtime (ms), completion timestamp (`redeemed`), soft-removal metadata, and announcement flag. |
| `<prefix>bonus` | Per-player admin bonus referral adjustments (may be positive or negative). |
| `<prefix>ip` | Join-address sightings (`player`, normalized `address`, last name, first/last seen) for alt review. |

Changes to `database.*` require a full server restart.

## Optional Redis sync

On multi-server networks, enabling `redis` in `config.yml` adds instant cross-server cache invalidation, immediate leaderboard refreshes, cross-server completion alerts, and shared language syncing. See [Configuration](Configuration#redis-redis) and [Network and Domains](Network-and-Domains#cross-server-sync-with-redis).

## Building from source

XaliRefer lives in the [xali-refer](https://github.com/Xalitoria/xali-refer) repository (part of the Xali multi-module Gradle workspace).

```console
user $ git clone https://github.com/Xalitoria/xali-refer.git
user $ cd xali-refer
user $ ./gradlew :refer:paper:shadowJar :refer:velocity:shadowJar
```

Built jars are output to `build/libs/refer/`:
- `xali-refer-<version>-paper.jar` — Paper/Folia plugin (bundles `refer/api` and `refer/common`).
- `xali-refer-<version>-velocity.jar` — Velocity relay plugin (bundles `refer/common`).

To run the unit and integration test suite without a live server:

```console
user $ ./gradlew :refer:test
```

## Removal

Delete the Paper and Velocity jars from `plugins/`. The plugin directory `plugins/XaliRefer/` and the four database tables (`<prefix>player`, `<prefix>referral`, `<prefix>bonus`, `<prefix>ip`) remain intact.

> [!WARNING]
> The `<prefix>ip` table stores player IP addresses (personal data). Drop that table if you permanently uninstall XaliRefer.
