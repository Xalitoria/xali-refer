# Configuration

Edit `plugins/XaliRefer/config.yml` to set your referral domain, playtime goal, rewards, leaderboards, and database. Missing files are created with helpful comments, and **your edits are never overwritten** on startup or reload.

> [!TIP]
> After updating XaliRefer, any new keys use safe defaults automatically. To see fresh comments and defaults, temporarily rename `config.yml` and run `/refer admin reload`.

## Configuration Files

| Path | Purpose |
|---|---|
| `plugins/XaliRefer/config.yml` | Main settings (domain, claim rules, playtime goal, rewards, leaderboards, menus, IP log, database, Redis, webhooks, and proxy). |
| `plugins/XaliRefer/language/<language>.yml` | Chat messages, headers, footers, period names, and time unit words (`en-us.yml` by default). |
| `plugins/XaliRefer/menus/refer.conf` | Default XaliMenu hub (`xalirefer:refer`). Created when XaliMenu is installed and `menu.write-menus: true`. |
| `plugins/XaliRefer/menus/top.conf` | Default XaliMenu leaderboard (`xalirefer:top`). |
| `plugins/XaliRefer/xalirefer.db` | Local SQLite database file (when `database.type: sqlite`). |

### Duration Syntax

Time settings (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) accept `d` (days), `h` (hours), `m` (minutes), `s` (seconds), and combinations like `1h 30m` or `2d 12h`.

If a setting is invalid, XaliRefer disables itself on startup and prints the exact key to fix. During `/refer admin reload`, bad edits are rejected safely and your current settings stay running.

## Starter Configurations

### Single Server

Paper or Folia server with local SQLite:

**File:** `plugins/XaliRefer/config.yml`
```yaml
debug: false
language: "en-us"
domain: "example.com"           # Players share <name>.example.com

proxy:
  enabled: false                # Single server; set to true behind Velocity

referral:
  window: "1d"                  # New players have 24 hours to claim a referral
  lock-in: true                 # Lock players to their first referrer
  reserved:                     # Normal addresses that never trigger referrals
    - "www"
    - "play"
    - "mc"
    - "store"

playtime:
  requirement: "2h"             # Active playtime needed to finish a referral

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
  enabled: true                 # Log join IPs so staff can review alts

database:
  type: "sqlite"
  table-prefix: "xalirefer_"
  sqlite:
    filename: "xalirefer.db"
```

### Multi-Server Network

Use the same database, Redis, and proxy settings on every backend Paper/Folia server behind Velocity:

**File:** `plugins/XaliRefer/config.yml`
```yaml
debug: false
language: "en-us"
domain: "example.com"

proxy:
  enabled: true                 # Read signed join addresses from Velocity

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
  type: "mariadb"               # Use mariadb (not mysql) for MariaDB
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
  enable: true                  # Optional fast shared memory server for instant sync
  host: "127.0.0.1"
  port: 6379
  username: ""
  password: "redis-password"
  ssl: false
  prefix: "xalirefer"
```

## Main Config Reference

Settings in `plugins/XaliRefer/config.yml`.

### General and Domain Tracking

| Key | Default | Behavior |
|---|---|---|
| `debug` | `false` | Turns on detailed debug logs. You can also toggle it live with `/refer admin debug`. |
| `language` | `en-us` | Loads `plugins/XaliRefer/language/<language>.yml` and formats numbers and times for that region. |
| `domain` | `xalitoria.com` | Base domain for referral addresses (`<player>.<domain>`). Cannot be blank or start with `.`. |
| `proxy.enabled` | `true` | `true` reads join addresses from the signed Velocity relay. `false` reads them directly on Paper/Folia. Requires a full server restart to change. |

### Referral Claim Rules

| Key | Default | Behavior |
|---|---|---|
| `referral.window` | `1d` | How long after their first join a new player has to pick a referrer. Set to `0s` to allow claims at any time. |
| `referral.lock-in` | `true` | `true` locks a player to their first valid referrer. `false` lets them switch before finishing, **resetting their referral playtime to `0`**. |
| `referral.reserved` | `["www", "play", "mc"]` | Subdomains ignored as normal server addresses (no referral, no chat warning). Players on this list cannot be chosen as someone's referrer. |

### Active Playtime and Completion

| Key | Default | Behavior |
|---|---|---|
| `playtime.requirement` | `2h` | Active playtime needed from XaliPlaytime before the referral completes. Must be greater than `0s`. AFK rules live in [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/). |
| `completion.commands` | `[]` | Console commands run on the completing server. Supports `{player}`, `{player_uuid}`, `{referrer}`, and `{referrer_uuid}`. Leading `/` is stripped automatically. |

**File:** `plugins/XaliRefer/config.yml` (excerpt)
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
| `leaderboard.refresh` | `5m` | How often all 9 period leaderboards reload from the database (`> 0s`). See refresh timing below. |
| `leaderboard.per-page` | `10` | Rows per page in `/refer top`, `/refer list`, and paged admin commands (`>= 1`). |
| `leaderboard.time-zone` | `""` | Time zone (like `America/New_York` or `Europe/Paris`) for daily, weekly, monthly, and yearly boards. Blank uses the server's clock zone. |
| `leaderboard.week-starts-on` | `monday` | First day of the weekly leaderboard (`monday` through `sunday`). |

What refreshes when:

- **Every `leaderboard.refresh` (default `5m`) and at midnight:** All 9 period leaderboards reload from the database.
- **Right away (local or over Redis):** Completions, bonus edits, removals, restores, and resets clear cached player data **and** rebuild leaderboards immediately.
- **Cache only (over Redis):** New claims and referrer switches clear cached player data right away without rebuilding leaderboards (since rankings have not changed yet).

### XaliMenu Integration

| Key | Default | Behavior |
|---|---|---|
| `menu.enabled` | `true` | Enables XaliMenu integration when [XaliMenu](https://wiki.xalitoria.com/xali-menu/) is installed. |
| `menu.main` | `xalirefer:refer` | Menu opened by `/refer menu` (and `/refer` when `menu.open-on-root: true`). |
| `menu.top` | `xalirefer:top` | Menu opened by `/refer menu top`. |
| `menu.open-on-root` | `false` | When `true` and XaliMenu is installed, `/refer` opens `menu.main` instead of printing chat lines. |
| `menu.write-menus` | `true` | Writes missing default menus into `plugins/XaliRefer/menus/`. Existing files are replaced only by `/refer admin menus reset [refer\|top]`. |

### Join-Address Log

| Key | Default | Behavior |
|---|---|---|
| `log.enabled` | `true` | Saves each player's join IP address so staff can review suspected alts with `/refer admin log`. Setting `false` stops new logs while keeping old records. |

### Database

Changing any `database.*` setting requires a **full server restart** (`/refer admin reload` does not reconnect the database).

| Key | Default | Behavior |
|---|---|---|
| `database.type` | `sqlite` | `sqlite`, `mariadb`, or `mysql`. Use `mariadb` for MariaDB servers. |
| `database.table-prefix` | `xalirefer_` | Prefix for all four tables (letters, digits, and underscores only). |
| `database.sqlite.filename` | `xalirefer.db` | SQLite filename inside `plugins/XaliRefer/`. |
| `database.mysql.host` | `localhost` | Remote MariaDB or MySQL host. |
| `database.mysql.port` | `3306` | Remote database port. |
| `database.mysql.database` | `xalirefer` | Database name. |
| `database.mysql.username` | `root` | Database username. |
| `database.mysql.password` | `""` | Database password. |
| `database.mysql.use-ssl` | `false` | Encrypts database connections with TLS/SSL. |
| `database.mysql.pool-size` | `10` | Maximum simultaneous database connections. |

### Redis

Redis is an optional fast shared memory server that lets your Minecraft servers pass instant updates to each other.

| Key | Default | Behavior |
|---|---|---|
| `redis.enable` | `false` | Enables Redis sync for instant cache clearing, cross-server completion alerts, and shared language files. |
| `redis.host` | `localhost` | Redis server host. |
| `redis.port` | `6379` | Redis port (`1`–`65535`). |
| `redis.username` | `""` | Optional Redis username (if your Redis server uses named user accounts). |
| `redis.password` | `""` | Optional Redis password. |
| `redis.ssl` | `false` | Encrypts the Redis connection with TLS (`rediss://`). |
| `redis.prefix` | `xalirefer` | Prefix keeping XaliRefer keys separate from other plugins on the same Redis server. |

### Webhooks

Webhooks let XaliRefer talk to outside tools. **Outgoing webhooks** send alerts to Discord or a website, and **incoming webhooks** let your website or bot read referral data or run admin actions.

#### Outgoing Webhooks

Example Discord webhook for finished referrals and raffle winners:

**File:** `plugins/XaliRefer/config.yml` (excerpt)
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
| `webhooks.outgoing.enabled` | `false` | Turns on outgoing event notifications. |
| `webhooks.outgoing.url` | `""` | Target `https://` URL (or a Discord webhook URL when `format: discord`). |
| `webhooks.outgoing.allow-insecure-http` | `false` | Allows plain `http://` URLs for local or private networks only. |
| `webhooks.outgoing.format` | `json` | `json` (raw JSON data) or `discord` (ready-to-read Discord embed). |
| `webhooks.outgoing.auth.type` | `none` | `none`, `bearer`, `header`, `basic`, or `hmac-sha256` (signed requests; see below). |
| `webhooks.outgoing.auth.token` | `""` | Secret token for `bearer` or `header` auth. |
| `webhooks.outgoing.auth.header-name` | `X-API-Key` | Custom header name when `auth.type: header`. |
| `webhooks.outgoing.auth.username` / `password` | `""` | Login details for `basic` auth. |
| `webhooks.outgoing.auth.secret` | `""` | Shared secret password used for `hmac-sha256` signed requests (see **Advanced: Signed Requests** below). |
| `webhooks.outgoing.events` | `[]` | Events to send (empty sends all): `referral_claimed`, `referral_switched`, `referral_completed`, `referral_removed`, `referral_restored`, `referral_reset`, `bonus_changed`, `raffle_drawn`. |
| `webhooks.outgoing.timeout-seconds` | `10` | Per-request timeout in seconds (`>= 1`). |
| `webhooks.outgoing.max-retries` | `3` | Retry count (`0`–`10`) on server or network errors with longer waits between tries, plus `429 Retry-After` cooldown handling. |

#### Incoming Webhooks

| Key | Default | Behavior |
|---|---|---|
| `webhooks.incoming.enabled` | `false` | Starts the built-in authenticated HTTP API server. |
| `webhooks.incoming.host` | `127.0.0.1` | Address to listen on. Keep `127.0.0.1` unless behind a web proxy or firewall. |
| `webhooks.incoming.port` | `8194` | Port the HTTP server listens on (`1`–`65535`). |
| `webhooks.incoming.auth.type` | `bearer` | Required auth type: `bearer`, `header`, `basic`, or `hmac-sha256`. `none` or blank passwords are **refused** on startup. |
| `webhooks.incoming.auth.*` | *(same fields as outgoing)* | Login details for the chosen auth type. |
| `webhooks.incoming.max-timestamp-skew-seconds` | `300` | Maximum clock difference allowed for signed (`hmac-sha256`) requests (`>= 1`). |

Incoming HTTP endpoints:

| Endpoint | Method | Auth | Purpose |
|---|---|---|---|
| `/health` | `GET` | No | Health check (`{"ok":true,"status":"ok"}`). |
| `/refer/profile?player=<name\|uuid>` | `GET` | Yes | Player standing, rank, referral address, pending count, and referral status. |
| `/refer/online?all=true\|false` | `GET` | Yes | Online referred players. `all=false` (default) returns open referrals only; `all=true` returns all referrals (open, completed, and removed). Includes vanished staff. |
| `/refer/leaderboard?period=all&limit=10` | `GET` | Yes | Top referrers for any period (`limit` `1`–`100`). |
| `/refer/stats` | `GET` | Yes | Overall server referral counts and online totals. Includes vanished staff in online counts. |
| `/refer/action` | `POST` | Yes | Runs `give_bonus`, `take_bonus`, `set_bonus`, `redeem`, `set_referrer`, `remove`, `restore`, or `reset` using a JSON body (see fields below). |

`POST /refer/action` JSON body fields:

- `action` *(required)*: `"give_bonus"`, `"take_bonus"`, `"set_bonus"`, `"redeem"`, `"set_referrer"`, `"remove"`, `"restore"`, or `"reset"`.
- `player` *(required)*: Target player's username or UUID.
- `referrer` *(required for `set_referrer`)*: Referrer's username or UUID.
- `amount` *(integer, default `1`)*: Used by `give_bonus` and `take_bonus` (must be `> 0`) and `set_bonus` (accepts `0` or negative numbers).
- `by` *(optional, default `"webhook"`)*: Actor name recorded for `set_referrer`, `remove`, and `reset`.

#### Advanced: Signed Requests

A signature proves the request really came from your app and wasn't changed along the way. Both sides use your shared secret password to make a matching HMAC-SHA256 fingerprint from the current time and message.

- **Outgoing webhooks (`webhooks.outgoing.auth.type: hmac-sha256`):** XaliRefer sends `X-XaliRefer-Timestamp` (current time in milliseconds since 1970) and `X-XaliRefer-Signature: sha256=<hex>` (lowercase letters and digits), signed over `<timestamp>.<body>`.
- **Incoming requests (`webhooks.incoming.auth.type: hmac-sha256`):** Send `X-XaliRefer-Timestamp` (plain whole number, no leading zeros) and `X-XaliRefer-Signature: sha256=<hex>`, signed over this exact UTF-8 text:

```text
<timestamp>.v1\n<METHOD>\n<TARGET>\n<BODY>
```

- `<timestamp>` — The exact millisecond number sent in `X-XaliRefer-Timestamp`.
- `<METHOD>` — Uppercase HTTP method (`GET` or `POST`).
- `<TARGET>` — The raw path plus query string (for example, `/refer/action` or `/refer/online?all=true`).
- `<BODY>` — The exact raw request body text (UTF-8; empty string for `GET`).
- **One-time use (replay protection):** Each signed request can only be used **once**, so nobody can copy and resend it later. XaliRefer remembers every accepted `(timestamp, signature)` pair for `2 × max-timestamp-skew-seconds` (default `600` seconds, up to `4,096` entries). Always generate a fresh timestamp for each request.

Example `POST /refer/action` request signed with HMAC-SHA256:

```bash
SECRET="your-shared-secret"
TS=$(python3 -c 'import time; print(time.time_ns() // 1_000_000)') # Portable; on Linux you can also use GNU: $(date +%s%3N)
METHOD="POST"
TARGET="/refer/action"
BODY='{"action":"give_bonus","player":"Steve","amount":2}'

SIG=$(printf '%s.v1\n%s\n%s\n%s' "$TS" "$METHOD" "$TARGET" "$BODY" \
  | openssl dgst -sha256 -hmac "$SECRET" -hex | awk '{print $NF}')

curl -X POST "http://127.0.0.1:8194${TARGET}" \
  -H "Content-Type: application/json" \
  -H "X-XaliRefer-Timestamp: ${TS}" \
  -H "X-XaliRefer-Signature: sha256=${SIG}" \
  -d "$BODY"
```

Example JSON response:

```json
{"ok":true,"message":"Bonus updated to 2"}
```

## Language File

`plugins/XaliRefer/language/<language>.yml` (`en-us.yml` by default) controls all player and staff messages using MiniMessage, `&` color codes, and named placeholders.

- Set any optional line (like `footer` or `top.yours`) to `""` to hide it.
- Every line in a paged section (`top`, `list`, `online`, `pending`, `log`) supports page placeholders like `{command}`, `{previous_page}`, and `{next_page}`.
- `info.address` and `info.address-copy` support MiniMessage `<click:copy_to_clipboard:'{address}'>` and `<hover:show_text:...>` tags.
- `periods.*` sets the friendly names placed into `{period}` on leaderboards and raffles.
- `words` sets singular and plural time words (`second`, `seconds`, `minute`, `minutes`, `hour`, `hours`, `day`, `days`, and `separator`).

Example clickable page buttons for `/refer top`:

**File:** `plugins/XaliRefer/language/en-us.yml` (excerpt)
```yaml
top:
  header: "&dTop referrers, {period} &7({current_page}/{last_page})"
  entry: "&d#{position} &f{player} &7- &a{count|number}"
  yours: "&7Your rank: &d#{position} &7(&a{count|number} referrals&7)"
  footer: "<click:run_command:'/{command} {previous_page}'>&e[Previous]</click> &7Page {current_page}/{last_page} <click:run_command:'/{command} {next_page}'>&e[Next]</click>"
```

See [Placeholders](Placeholders#internal-message-placeholders) for every available message placeholder.

## Velocity Configuration

`xali-refer-<version>-velocity.jar` has **no config file**. It reads Velocity's forwarding secret automatically from `VELOCITY_FORWARDING_SECRET` or `velocity.toml` and relays join addresses on `xalirefer:main`.
