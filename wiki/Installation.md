# Installation

XaliRefer runs on standalone Paper/Folia servers and multi-server Velocity networks.

## Requirements

| Component | Requirement | Notes |
|---|---|---|
| Server | [Paper](https://papermc.io/downloads/paper) or [Folia](https://papermc.io/software/folia) `26.x` (API `26.2+`) | Folia-safe; loads at `POSTWORLD`. |
| Java | Java `25` | Required for Paper/Folia `26.x` plugins (`refer/common` targets Java `17`). |
| Proxy *(optional)* | [Velocity](https://papermc.io/downloads/velocity) `4.x` | Required only when `proxy.enabled: true`. |
| Hard dependency | [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) | Must be installed and enabled on every Paper/Folia server running XaliRefer. |
| DNS | Wildcard record (`*.example.com`) | Routes `<player>.<domain>` to the proxy or server. See [Network and Domains](Network-and-Domains#dns-setup). |
| Soft dependencies | [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI), [XaliMenu](https://wiki.xalitoria.com/xali-menu/), [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) / [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/), [ConditionalEvents](https://www.spigotmc.org/resources/conditionalevents-custom-actions-for-specific-events.82271/) | Detected automatically on startup when present. |

> [!IMPORTANT]
> LuckPerms is **not** required. XaliRefer stores players, referrals, bonuses, and IP logs in its own SQLite or MariaDB/MySQL database.

## Paper or Folia setup

1. Copy `xali-refer-<version>-paper.jar` (current release: `0.7.3`) and **XaliPlaytime** into `plugins/`.
2. Start the server once to generate files under `plugins/XaliRefer/`:
   - `config.yml` — plugin settings
   - `language/en-us.yml` — chat messages and duration words
   - `menus/refer.conf`, `menus/top.conf` — created when XaliMenu is installed and `menu.write-menus: true`
   - `xalirefer.db` — SQLite database (when `database.type: sqlite`)
3. Set `domain` in `config.yml`. On a standalone server (no Velocity), also set `proxy.enabled: false`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
domain: "example.com"

proxy:
  enabled: false
```

4. Run `/refer admin reload` (restart the server after changing `database` or `proxy.enabled`).

## Velocity setup

Behind Velocity, backend servers see the proxy connection rather than the hostname the client typed. The Velocity plugin reads `player.virtualHost` on initial join and sends it over a signed plugin channel (`xalirefer:main`).

1. Copy `xali-refer-<version>-velocity.jar` into Velocity's `plugins/` directory.
2. Enable modern forwarding in Velocity:

**File:** `velocity.toml`
```toml
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"
```

3. Set the same secret on each backend Paper/Folia server:

**File:** `config/paper-global.yml`
```yaml
proxies:
  velocity:
    enabled: true
    online-mode: true
    secret: "your-shared-secret"
```

4. Keep `proxy.enabled: true` (the default) in every backend server's `plugins/XaliRefer/config.yml`.
5. Restart Velocity and all backend servers. Expected startup logs:
   - Paper: `Velocity forwarding found: referral addresses are read from the proxy plugin`
   - Velocity: `XaliRefer relay ready on xalirefer:main`

### Forwarding secret discovery

The forwarding secret is read from existing server configuration; do not duplicate it in XaliRefer's config:

- **Velocity**: Checks `VELOCITY_FORWARDING_SECRET` first, then reads `forwarding-secret-file` from `velocity.toml` (falling back to `forwarding.secret` in the proxy root directory).
- **Paper / Folia**: Reads `proxies.velocity.secret` from `config/paper-global.yml` when `proxies.velocity.enabled` is `true`.

> [!WARNING]
> `SignedFrames` rejects messages whose timestamp differs by more than **60 seconds**. Keep clocks synchronized via NTP between Velocity and all backend servers (check with `timedatectl status`).

## Database setup

Single servers use local SQLite (`plugins/XaliRefer/xalirefer.db`) by default. Multi-server networks must point every backend server at one shared MariaDB or MySQL database.

**File:** `plugins/XaliRefer/config.yml`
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
> Always set `database.type: mariadb` for MariaDB servers. The MySQL driver queries `INFORMATION_SCHEMA` metadata that MariaDB 11+ does not expose and fails during migration.

XaliRefer creates and migrates four tables on startup:

| Table | Contents |
|---|---|
| `<prefix>player` | Seen players (UUID, latest name, lowercase name index, first/last seen timestamps). |
| `<prefix>referral` | One row per referred player: referrer UUID, creation time, active playtime (ms), completion time (`redeemed`), soft-removal metadata, and announcement flag. |
| `<prefix>bonus` | Per-player admin bonus adjustments (positive or negative). |
| `<prefix>ip` | Join IP sightings (`player`, normalized `address`, last name, first/last seen) for alt review. |

Changes under `database` require a full server restart.

## Optional Redis sync

On multi-server networks, enabling `redis` adds immediate cache invalidation, leaderboard refreshes, cross-server completion alerts, and shared language syncing. See [Configuration](Configuration#redis) and [Network and Domains](Network-and-Domains#cross-server-sync-with-redis).

## Building from source

XaliRefer builds from the [xali-refer](https://github.com/Xalitoria/xali-refer) repository using the Gradle wrapper and Java 25:

```console
user $ git clone https://github.com/Xalitoria/xali-refer.git
user $ cd xali-refer
user $ ./gradlew :paper:shadowJar :velocity:shadowJar
```

Output jars:
- `paper/build/libs/xali-refer-<version>-paper.jar` — Paper/Folia plugin (bundles `api` and `common`).
- `velocity/build/libs/xali-refer-<version>-velocity.jar` — Velocity relay plugin (bundles `common`).

Run tests without a live server:

```console
user $ ./gradlew test
```

## Removal

Remove the Paper and Velocity jars from `plugins/`. The `plugins/XaliRefer/` directory and the four database tables (`<prefix>player`, `<prefix>referral`, `<prefix>bonus`, `<prefix>ip`) remain intact.

> [!WARNING]
> The `<prefix>ip` table stores player IP addresses (personal data). Drop this table when permanently uninstalling XaliRefer.
