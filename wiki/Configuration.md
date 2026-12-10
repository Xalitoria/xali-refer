# Configuration

XaliRefer reads YAML files from `plugins/XaliRefer/`. Missing files are created with commented defaults; existing files are never overwritten on startup or reload.

> [!TIP]
> After upgrading, new keys use their default values automatically. To view all current defaults and comments, temporarily rename `config.yml` and run `/refer admin reload`.

## Files

| Path | Purpose |
|---|---|
| `plugins/XaliRefer/config.yml` | Core plugin settings (domain, claim rules, playtime goal, rewards, leaderboards, menus, IP log, database, Redis, webhooks, proxy). |
| `plugins/XaliRefer/language/<language>.yml` | Chat messages, headers, footers, period names, and duration words (default: `en-us.yml`). |
| `plugins/XaliRefer/menus/refer.conf` | Shipped XaliMenu hub (`xalirefer:refer`). Created when XaliMenu is installed and `menu.write-menus: true`. |
| `plugins/XaliRefer/menus/top.conf` | Shipped XaliMenu leaderboard (`xalirefer:top`). |
| `plugins/XaliRefer/xalirefer.db` | Local SQLite database (when `database.type: sqlite`). |

### Duration syntax

Duration keys (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) accept `d` (days), `h` (hours), `m` (minutes), `s` (seconds), and space-separated combinations such as `1h 30m` or `2d 12h`.

Invalid settings disable the plugin on startup with the offending key name. During `/refer admin reload`, invalid files are rejected and the active configuration remains unchanged.

---

## Example configurations

### Single server (Paper/Folia + SQLite)

**File:** `plugins/XaliRefer/config.yml`
```yaml
debug: false
language: "en-us"
domain: "example.com"

proxy:
  enabled: false # Standalone server: read join hostnames directly from Paper

referral:
  window: "1d"
  lock-in: true
  reserved:
    - "www"
    - "play"
    - "mc"
    - "store"

playtime:
  requirement: "2h"

completion:
  commands:
    - "eco give {referrer} 500"
    - "eco give {player} 250"

leaderboard:
  refresh: "5m"
  per-page: 10
  time-zone: "America/New_York"
  week-starts-on: "monday"

menu:
  enabled: true
  main: "xalirefer:refer"
  top: "xalirefer:top"
  open-on-root: false
  write-menus: true

log:
  enabled: true

database:
  type: "sqlite"
  table-prefix: "xalirefer_"
  sqlite:
    filename: "xalirefer.db"
```

### Multi-server network (Velocity + MariaDB + Redis)

Use the same database, Redis, and proxy settings on every backend Paper/Folia server.

**File:** `plugins/XaliRefer/config.yml`
```yaml
debug: false
language: "en-us"
domain: "example.com"

proxy:
  enabled: true # Read signed join hostnames from xali-refer-velocity.jar

referral:
  window: "1d"
  lock-in: true
  reserved:
    - "www"
    - "play"
    - "mc"
    - "lobby"
    - "hub"

playtime:
  requirement: "2h"

completion:
  commands:
    - "eco give {referrer} 500"
    - "eco give {player} 250"

leaderboard:
  refresh: "5m"
  per-page: 10
  time-zone: "UTC"
  week-starts-on: "monday"

menu:
  enabled: true
  main: "xalirefer:refer"
  top: "xalirefer:top"
  open-on-root: true
  write-menus: true

log:
  enabled: true

database:
  type: "mariadb" # Use mariadb (not mysql) for MariaDB servers
  table-prefix: "xalirefer_"
  mysql:
    host: "127.0.0.1"
    port: 3306
    database: "xalirefer"
    username: "xalirefer"
    password: "strong-password"
    use-ssl: false
    pool-size: 10

redis:
  enable: true
  host: "127.0.0.1"
  port: 6379
  username: ""
  password: "redis-password"
  ssl: false
  prefix: "xalirefer"
```

---

## `config.yml` reference

### General and domain tracking

| Key | Default | Behavior |
|---|---|---|
| `debug` | `false` | Enables verbose debug logging. Also toggled with `/refer admin debug`. |
| `language` | `en-us` | Selects `plugins/XaliRefer/language/<language>.yml` and the locale used by `SafeFiller` for numbers and durations. |
| `domain` | `xalitoria.com` | Base domain for referral addresses (`<player>.<domain>`). Must be non-blank and must not start with `.`. |
| `proxy.enabled` | `true` | `true` reads hostnames from the signed Velocity relay (`xalirefer:main`). `false` reads hostnames directly from Paper's `AsyncPlayerPreLoginEvent`. |

### Referral claim rules

| Key | Default | Behavior |
|---|---|---|
| `referral.window` | `1d` | Maximum time after first join to claim a referral (uses the earlier of Paper's `firstPlayed` and `player.first_seen`). Set to `0s` for no limit. |
| `referral.lock-in` | `true` | `true` locks a player to their first valid referrer. `false` allows switching to another valid referrer before completion and **resets referral playtime to `0`**. |
| `referral.reserved` | `["www", "play", "mc"]` | Subdomain labels ignored as normal server addresses. Creates no referral and sends no message. Players with a reserved username cannot be referred to. |

### Active playtime and completion

| Key | Default | Behavior |
|---|---|---|
| `playtime.requirement` | `2h` | Active playtime required from XaliPlaytime before completion. Must be greater than `0s`. AFK rules are set in [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/). |
| `completion.commands` | `[]` | Console commands run on the completing server. Supports `{player}`, `{player_uuid}`, `{referrer}`, and `{referrer_uuid}`. Leading `/` is stripped automatically. |

**File:** `plugins/XaliRefer/config.yml`
```yaml
completion:
  commands:
    - "lp user {referrer} parent addtemp supporter 30d"
    - "eco give {referrer} 500"
    - "eco give {player} 250"
```

### Leaderboards

| Key | Default | Behavior |
|---|---|---|
| `leaderboard.refresh` | `5m` | Interval for reloading all period snapshots from the database. Must be greater than `0s`. Also refreshes at midnight (`nextBoundary`) and after local/Redis changes. |
| `leaderboard.per-page` | `10` | Entries per page in `/refer top`, `/refer list`, and paginated admin commands. Minimum `1`. |
| `leaderboard.time-zone` | `""` | IANA time zone (e.g. `America/New_York`, `Europe/Paris`) for calendar periods (`day`, `week`, `month`, `year`). Empty uses the JVM time zone. |
| `leaderboard.week-starts-on` | `monday` | First day of a calendar week (`monday` for ISO 8601, `sunday`, `saturday`, etc.). |

### XaliMenu integration

| Key | Default | Behavior |
|---|---|---|
| `menu.enabled` | `true` | Enables XaliMenu integration when XaliMenu is installed. |
| `menu.main` | `xalirefer:refer` | Menu ID or name opened by `/refer menu` (and `/refer` when `menu.open-on-root: true`). |
| `menu.top` | `xalirefer:top` | Leaderboard menu ID or name opened by `/refer menu top`. |
| `menu.open-on-root` | `false` | When `true` and XaliMenu is installed, `/refer` with no arguments opens `menu.main` instead of printing chat info. |
| `menu.write-menus` | `true` | Writes missing shipped menus into `plugins/XaliRefer/menus/`. Existing files are replaced only via `/refer admin menus reset [refer\|top]`. |

### Join-address log

| Key | Default | Behavior |
|---|---|---|
| `log.enabled` | `true` | Records each player's normalized join IP in `<prefix>ip` for staff review via `/refer admin log`. Setting `false` stops new entries while keeping existing rows. |

### Database

| Key | Default | Behavior |
|---|---|---|
| `database.type` | `sqlite` | Backend: `sqlite`, `mariadb`, or `mysql`. Use `mariadb` for MariaDB servers. |
| `database.table-prefix` | `xalirefer_` | Prefix for all tables (`[A-Za-z0-9_]*`). Requires restart; changing it points at new empty tables. |
| `database.sqlite.filename` | `xalirefer.db` | SQLite file path inside `plugins/XaliRefer/`. |
| `database.mysql.host` | `localhost` | Remote MariaDB/MySQL host. |
| `database.mysql.port` | `3306` | Remote database port. |
| `database.mysql.database` | `xalirefer` | Database / schema name. |
| `database.mysql.username` | `root` | Database user. |
| `database.mysql.password` | `""` | Database password. |
| `database.mysql.use-ssl` | `false` | Enables TLS/SSL (`sslMode=verify-full` for MariaDB, `useSSL=true` for MySQL). |
| `database.mysql.pool-size` | `10` | Maximum HikariCP connection pool size. |

### Redis

| Key | Default | Behavior |
|---|---|---|
| `redis.enable` | `false` | Enables Redis pub/sub for cross-server cache invalidation, completion notifications, and shared language syncing. |
| `redis.host` | `localhost` | Redis hostname. |
| `redis.port` | `6379` | Redis port (`1..65535`). |
| `redis.username` | `""` | Optional Redis ACL username. |
| `redis.password` | `""` | Optional Redis password. |
| `redis.ssl` | `false` | Connects over TLS (`rediss`). |
| `redis.prefix` | `xalirefer` | Key and channel prefix (`<prefix>:events`, `<prefix>:messages`). Must not be blank. Change to isolate separate networks sharing one Redis server. |

### Webhooks

#### Outgoing webhooks

Example Discord webhook for completed referrals and raffle draws:

**File:** `plugins/XaliRefer/config.yml`
```yaml
webhooks:
  outgoing:
    enabled: true
    url: "https://discord.com/api/webhooks/YOUR_ID/YOUR_TOKEN"
    allow-insecure-http: false
    format: "discord"
    auth:
      type: "none"
    events:
      - "referral_completed"
      - "raffle_drawn"
    timeout-seconds: 10
    max-retries: 3
```

| Key | Default | Behavior |
|---|---|---|
| `webhooks.outgoing.enabled` | `false` | Enables async HTTP/HTTPS event delivery. |
| `webhooks.outgoing.url` | `""` | Target `https://` URL (or Discord webhook URL when `format: discord`). |
| `webhooks.outgoing.allow-insecure-http` | `false` | Permits plain `http://` URLs (local or internal services only). |
| `webhooks.outgoing.format` | `json` | Payload format: `json` (structured event object) or `discord` (colored embeds). |
| `webhooks.outgoing.auth.type` | `none` | Auth scheme: `none`, `bearer`, `header`, `basic`, or `hmac-sha256`. |
| `webhooks.outgoing.auth.token` | `""` | Token for `bearer` (`Authorization: Bearer <token>`) or `header` auth. |
| `webhooks.outgoing.auth.header-name` | `X-API-Key` | Custom header name when `auth.type: header`. |
| `webhooks.outgoing.auth.username` | `""` | Username for `basic` auth. |
| `webhooks.outgoing.auth.password` | `""` | Password for `basic` auth. |
| `webhooks.outgoing.auth.secret` | `""` | Signing secret for `hmac-sha256` (sends `X-XaliRefer-Timestamp` and `X-XaliRefer-Signature: sha256=<hex>`). |
| `webhooks.outgoing.events` | `[]` | Event filter (empty sends all): `referral_claimed`, `referral_switched`, `referral_completed`, `referral_removed`, `referral_restored`, `referral_reset`, `bonus_changed`, `raffle_drawn`. |
| `webhooks.outgoing.timeout-seconds` | `10` | Per-request timeout in seconds (minimum `1`). |
| `webhooks.outgoing.max-retries` | `3` | Retry count (`0..10`) with exponential backoff on 5xx/network failures and `Retry-After` handling on HTTP 429. |

#### Incoming webhooks

| Key | Default | Behavior |
|---|---|---|
| `webhooks.incoming.enabled` | `false` | Starts the built-in authenticated HTTP API server. |
| `webhooks.incoming.host` | `127.0.0.1` | Bind interface. Keep `127.0.0.1` unless behind a reverse proxy or firewall. |
| `webhooks.incoming.port` | `8194` | Listening TCP port (`1..65535`). |
| `webhooks.incoming.auth.type` | `bearer` | Required auth scheme: `bearer`, `header`, `basic`, or `hmac-sha256`. `none` or blank credentials are **refused** on startup. |
| `webhooks.incoming.auth.*` | *(same fields as outgoing)* | Credentials for the chosen scheme. For `hmac-sha256`, sign `v1\n<METHOD>\n<raw-path-and-query>\n<body>`. |
| `webhooks.incoming.max-timestamp-skew-seconds` | `300` | Maximum allowed skew for `X-XaliRefer-Timestamp` in `hmac-sha256` mode (minimum `1`). |

Incoming HTTP endpoints:

| Endpoint | Method | Auth | Purpose |
|---|---|---|---|
| `/health` | `GET` | No | Health check (`{"ok":true,"status":"ok"}`). |
| `/refer/profile?player=<name\|uuid>` | `GET` | Yes | Player standing, rank, address, pending count, and referral status. |
| `/refer/online?all=true\|false` | `GET` | Yes | Online players currently associated with referrals. |
| `/refer/leaderboard?period=all&limit=10` | `GET` | Yes | Top referrers for any period (`limit` `1..100`). |
| `/refer/stats` | `GET` | Yes | Aggregate server referral statistics. |
| `/refer/action` | `POST` | Yes | JSON actions: `give_bonus`, `take_bonus`, `set_bonus`, `redeem`, `set_referrer`, `remove`, `restore`, `reset`. |

---

## Language file (`language/<language>.yml`)

`plugins/XaliRefer/language/en-us.yml` defines all player-visible messages using MiniMessage, legacy `&` color codes, and `SafeFiller` placeholders.

- Set any line (including optional `footer` or `top.yours`) to `""` to omit it.
- Every line in a section (`info`, `top`, `list`, `online`, `pending`, `stats`, `log`) receives that section's full placeholder set, including pagination placeholders (`{command}`, `{previous_page}`, `{next_page}`).
- `info.address` and `info.address-copy` support MiniMessage `<click:copy_to_clipboard:'{address}'>` and `<hover:show_text:...>` tags.
- `periods.*` (`day`, `week`, `month`, `year`, `rolling-day`, `rolling-week`, `rolling-month`, `rolling-year`, `all`) defines the text inserted into `{period}` on leaderboards and raffles.
- `words` (`TimeWords`) defines singular/plural duration words (`second`, `seconds`, `minute`, `minutes`, `hour`, `hours`, `day`, `days`, `separator`).

See [Placeholders](Placeholders#internal-message-placeholders) for all template placeholders.

## Velocity configuration

`xali-refer-<version>-velocity.jar` has **no config file**. It reads Velocity's forwarding secret automatically from `VELOCITY_FORWARDING_SECRET` or `velocity.toml` (`forwarding-secret-file` / `forwarding.secret`) and relays join hostnames on `xalirefer:main`.
