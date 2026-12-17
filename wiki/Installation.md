# Installation

Install XaliRefer alongside XaliPlaytime on every Paper or Folia server. If you run a Velocity proxy network, also install the small Velocity relay jar so Paper can see the address each player typed.

## Requirements

| Component | Requirement | Notes |
|---|---|---|
| Server | [Paper](https://papermc.io/downloads/paper) or [Folia](https://papermc.io/software/folia) `26.x` | Folia-safe (`api-version: 26.2`). Requires **Java 25**. |
| Proxy *(optional)* | [Velocity](https://papermc.io/downloads/velocity) `4.x` | Only needed when `proxy.enabled: true`. |
| Hard dependency | [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) | Must be installed and running on every Paper/Folia server with XaliRefer. |
| DNS | Wildcard record (`*.example.com`) | Points `<player>.<domain>` to your proxy or server. See [Network and Domains](Network-and-Domains#dns-setup). |
| Optional plugins | [PlaceholderAPI](https://hangar.papermc.io/HelpChat/PlaceholderAPI), [XaliMenu](https://wiki.xalitoria.com/xali-menu/), [PremiumVanish](https://www.spigotmc.org/resources/premiumvanish-stay-hidden-bungee-velocity-support.14404/) / [SuperVanish](https://www.spigotmc.org/resources/supervanish-be-invisible.1331/), [ConditionalEvents](https://www.spigotmc.org/resources/conditionalevents-custom-actions-for-specific-events.82271/) | Detected automatically on startup when installed. |

> [!IMPORTANT]
> LuckPerms is **not** required. XaliRefer stores players, referrals, bonuses, and IP logs in its own SQLite, MariaDB, or MySQL database.

## Paper or Folia Setup

1. Download `xali-refer-<version>-paper.jar` and **XaliPlaytime**, and drop both into `plugins/`.
2. Start your server once to create files in `plugins/XaliRefer/`:
   - `config.yml` — Main settings
   - `language/en-us.yml` — Chat messages and time words
   - `menus/refer.conf` and `menus/top.conf` — Default XaliMenu GUIs (created when XaliMenu is present and `menu.write-menus: true`)
   - `xalirefer.db` — Local SQLite database (when `database.type: sqlite`)
3. Set `domain` in `config.yml`. On a standalone server without Velocity, set `proxy.enabled: false`:

   **File:** `plugins/XaliRefer/config.yml`
   ```yaml
   domain: "example.com"          # Base domain for <player>.example.com

   proxy:
     enabled: false               # Single server; set to true behind Velocity
   ```

4. Run `/refer admin reload`. Do a full server restart after changing `database` or `proxy.enabled`.

## Velocity Setup

Behind Velocity, Paper servers only see the proxy connection instead of the address the player typed. The Velocity relay reads that address on first connect and sends it over a signed channel (`xalirefer:main`) so nobody can fake it.

1. Copy `xali-refer-<version>-velocity.jar` into Velocity's `plugins/` folder.
2. Turn on modern forwarding in Velocity:

   **File:** `velocity.toml`
   ```toml
   player-info-forwarding-mode = "modern"
   forwarding-secret-file = "forwarding.secret"
   ```

3. Use the exact same forwarding secret on every backend Paper/Folia server:

   **File:** `config/paper-global.yml`
   ```yaml
   proxies:
     velocity:
       enabled: true
       online-mode: true
       secret: "your-shared-secret"
   ```

4. Keep `proxy.enabled: true` (the default) in every backend server's `plugins/XaliRefer/config.yml`.
5. Restart Velocity and all backend servers. Look for these startup lines:
   - Paper: `Velocity forwarding found: referral addresses are read from the proxy plugin`
   - Velocity: `XaliRefer relay ready on xalirefer:main`

### Forwarding Secret Discovery

XaliRefer reads your existing Velocity and Paper forwarding secret automatically — you never have to copy it into XaliRefer's config:

- **Velocity:** Checks the `VELOCITY_FORWARDING_SECRET` environment variable first, then reads `forwarding-secret-file` from `velocity.toml` (falling back to `forwarding.secret`).
- **Paper / Folia:** Reads `proxies.velocity.secret` from `config/paper-global.yml` when `proxies.velocity.enabled` is `true`.

> [!WARNING]
> Signed relay messages expire after **60 seconds**. Keep server clocks synced with NTP (automatic network time sync) across Velocity and all backend servers (check with `timedatectl status`).

## Database Setup

Single servers work right away with local SQLite. Multi-server networks should point every backend server at one shared MariaDB or MySQL database. On startup, XaliRefer creates four tables under `database.table-prefix` (default `xalirefer_`) to store players, referrals, bonuses, and join IP logs. Always restart the server after changing `database` settings.

### SQLite

Default setup for a single server. Stores everything in `plugins/XaliRefer/xalirefer.db`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
database:
  type: "sqlite"
  table-prefix: "xalirefer_"
  sqlite:
    filename: "xalirefer.db"
```

### MariaDB / MySQL

1. Create a database and user on your MariaDB or MySQL server:

   ```sql
   CREATE DATABASE xalirefer CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'xalirefer'@'%' IDENTIFIED BY 'strong-password';
   GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, INDEX, ALTER ON xalirefer.* TO 'xalirefer'@'%';
   FLUSH PRIVILEGES;
   ```

2. Point every backend Paper/Folia server at that database:

   **File:** `plugins/XaliRefer/config.yml`
   ```yaml
   database:
     type: "mariadb"              # Always use mariadb for MariaDB, mysql for MySQL
     table-prefix: "xalirefer_"
     mysql:
       host: "127.0.0.1"
       port: 3306
       database: "xalirefer"
       username: "xalirefer"
       password: "strong-password"
       use-ssl: false
       pool-size: 10
   ```

> [!TIP]
> Always set `database.type: "mariadb"` for MariaDB servers. Using `"mysql"` on MariaDB 11+ causes a startup error during table setup.

## Optional Redis Sync

**Redis** is an optional fast shared memory server that lets your Minecraft servers pass instant updates to each other. Turning on `redis` adds instant cache clearing, instant leaderboard updates, cross-server completion alerts, and shared language files. See [Configuration](Configuration#redis) and [Network and Domains](Network-and-Domains#cross-server-sync-with-redis).

## Building from Source

Build from the [xali-refer](https://github.com/Xalitoria/xali-refer) repository using Gradle and Java 25:

```bash
git clone https://github.com/Xalitoria/xali-refer.git
cd xali-refer
./gradlew :paper:shadowJar :velocity:shadowJar
```

Output jars:

- `build/libs/xali-refer-<version>-paper.jar` — Paper/Folia plugin
- `build/libs/xali-refer-<version>-velocity.jar` — Velocity relay plugin

Run unit tests without a live server:

```bash
./gradlew test
```

## Uninstalling

Delete the Paper and Velocity jars from `plugins/`. Your `plugins/XaliRefer/` folder and database tables stay safe in case you reinstall later.

> [!WARNING]
> The `<prefix>ip` table stores player IP addresses (personal data). Drop that table from your database if you permanently uninstall XaliRefer.
