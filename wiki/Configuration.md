# Configuration

XaliRefer stores all settings in YAML files under `plugins/XaliRefer/`. Every file is written with commented defaults only when missing and is **never overwritten** on startup or reload, preserving your comments and formatting.

> [!TIP]
> When upgrading XaliRefer, newly added settings automatically take their default values until you add them to your file. To inspect a fresh copy of all defaults and comments, temporarily rename your file and run `/refer admin reload`.

## Configuration files

| File | Purpose |
|---|---|
| `plugins/XaliRefer/config.yml` | Core plugin settings (domain, claim rules, playtime requirement, completion commands, leaderboards, menus, IP log, database, Redis, webhooks, proxy). |
| `plugins/XaliRefer/language/<language>.yml` | All chat messages, headers, footers, period display names, and duration words (default: `en-us.yml`). |
| `plugins/XaliRefer/menus/refer.conf` | Shipped XaliMenu referral hub (`xalirefer:refer`). Written when XaliMenu is installed and `menu.write-menus: true`. |
| `plugins/XaliRefer/menus/top.conf` | Shipped XaliMenu top referrers leaderboard (`xalirefer:top`). |
| `plugins/XaliRefer/xalirefer.db` | Local SQLite database file (when `database.type: sqlite`). |

### Duration syntax

Duration keys (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) accept human-readable units: `d` (days), `h` (hours), `m` (minutes), `s` (seconds), and space-separated combinations such as `1h 30m` or `2d 12h`.

If a setting fails validation on startup, XaliRefer disables itself with an error naming the invalid key. During `/refer admin reload`, invalid files are rejected safely and the previous configuration remains active.

---

## `config.yml` reference

### General & domain tracking

| Key | Default | Validation / Behavior |
|---|---|---|
| `debug` | `false` | Enables verbose debug logging. Can be toggled live with `/refer admin debug`. |
| `language` | `en-us` | Selects `plugins/XaliRefer/language/<language>.yml` and the locale used by `SafeFiller` for numbers and durations. |
| `domain` | `xalitoria.com` | Base domain for referral hostnames (`<player>.<domain>`). Must be non-blank and must not start with `.`. |
| `proxy.enabled` | `true` | `true` reads join hostnames from the signed Velocity relay (`xalirefer:main`). `false` reads hostnames directly from Paper's `AsyncPlayerPreLoginEvent` (standalone servers). |

### Referral claim rules (`referral`)

| Key | Default | Meaning |
|---|---|---|
| `referral.window` | `1d` | Maximum time after a player's first join during which they can claim a new referral. Uses the earliest of Paper's `firstPlayed` and XaliRefer's `player.first_seen`. Set to `0s` for no limit. |
| `referral.lock-in` | `true` | When `true`, a player is locked to the first valid referrer they join with and later referral addresses are refused. When `false`, joining with another valid referrer's address before completion switches to that referrer and **resets referral playtime to `0`**. |
| `referral.reserved` | `["www", "play", "mc"]` | Subdomain labels treated as normal server addresses rather than player names. Joining through a reserved subdomain creates no referral and sends no message. Players whose username matches a reserved label cannot be referred to. |

### Active playtime & completion (`playtime`, `completion`)

| Key | Default | Meaning |
|---|---|---|
| `playtime.requirement` | `2h` | Required active playtime credited from XaliPlaytime before a referral completes. Must be greater than `0s`. AFK thresholds and anti-AFK-machine rules are configured in [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki). |
| `completion.commands` | `[]` | Console commands executed on the server where the player completes their referral. Supports `{player}`, `{player_uuid}`, `{referrer}`, and `{referrer_uuid}`. Leading `/` is stripped automatically. |

Example `completion.commands`:

```yaml
completion:
  commands:
    - "lp user {referrer} parent addtemp supporter 30d"
    - "eco give {referrer} 500"
    - "eco give {player} 250"
```

### Leaderboards (`leaderboard`)

| Key | Default | Meaning |
|---|---|---|
| `leaderboard.refresh` | `5m` | Interval for refreshing all period leaderboards from the database. Must be greater than `0s`. Leaderboards also refresh automatically at midnight (`nextBoundary`) and after local/Redis mutations. |
| `leaderboard.per-page` | `10` | Entries per page in `/refer top`, `/refer list`, and admin paginated listings. Must be at least `1`. |
| `leaderboard.time-zone` | `""` | IANA time zone (e.g. `America/New_York`, `Europe/Paris`) used for calendar periods (`day`, `week`, `month`, `year`). Empty uses the server's JVM time zone. |
| `leaderboard.week-starts-on` | `monday` | First day of a calendar week (`monday` for ISO 8601, `sunday`, `saturday`, etc.). |

### XaliMenu integration (`menu`)

| Key | Default | Meaning |
|---|---|---|
| `menu.enabled` | `true` | Enables XaliMenu integration when XaliMenu is installed. |
| `menu.main` | `xalirefer:refer` | Menu ID or name opened by `/refer menu` (and `/refer` when `menu.open-on-root: true`). |
| `menu.top` | `xalirefer:top` | Leaderboard menu ID or name opened by `/refer menu top`. |
| `menu.open-on-root` | `false` | When `true` and XaliMenu is installed, running `/refer` with no arguments opens `menu.main` instead of printing chat info. |
| `menu.write-menus` | `true` | Writes missing shipped menus into `plugins/XaliRefer/menus/`. Existing files are never overwritten unless an admin runs `/refer admin menus reset [refer\|top]`. |

### Join-address log (`log`)

| Key | Default | Meaning |
|---|---|---|
| `log.enabled` | `true` | Records the normalized IP address each player connects from in `<prefix>ip` so staff can review shared accounts with `/refer admin log`. Setting this to `false` stops new recordings while keeping existing rows. |

### Database (`database`)

| Key | Default | Meaning |
|---|---|---|
| `database.type` | `sqlite` | Storage backend: `sqlite`, `mariadb`, or `mysql`. Use `mariadb` for MariaDB servers. |
| `database.table-prefix` | `xalirefer_` | Prefix prepended to every table (`[A-Za-z0-9_]*`). Requires a restart; changing the prefix points at new, empty tables. |
| `database.sqlite.filename` | `xalirefer.db` | SQLite filename inside `plugins/XaliRefer/`. |
| `database.mysql.host` | `localhost` | Remote MariaDB/MySQL host. |
| `database.mysql.port` | `3306` | Remote database port. |
| `database.mysql.database` | `xalirefer` | Database / schema name. |
| `database.mysql.username` | `root` | Database user. |
| `database.mysql.password` | `""` | Database password. |
| `database.mysql.use-ssl` | `false` | Enables TLS/SSL (`sslMode=verify-full` for MariaDB, `useSSL=true` for MySQL). |
| `database.mysql.pool-size` | `10` | Maximum HikariCP connection pool size. |

### Redis (`redis`)

| Key | Default | Meaning |
|---|---|---|
| `redis.enable` | `false` | Enables Redis pub/sub for cross-server cache invalidations, instant completion notifications, and shared locales. |
| `redis.host` | `localhost` | Redis server hostname. |
| `redis.port` | `6379` | Redis port (`1..65535`). |
| `redis.username` | `""` | Optional Redis ACL username. |
| `redis.password` | `""` | Optional Redis password. |
| `redis.ssl` | `false` | Connects over TLS (`rediss`). |
| `redis.prefix` | `xalirefer` | Key and channel prefix (`<prefix>:events`, `<prefix>:messages`). Must not be blank. Change this to isolate separate networks sharing one Redis instance. |

### Webhooks (`webhooks`)

#### Outgoing webhooks (`webhooks.outgoing`)

| Key | Default | Meaning |
|---|---|---|
| `webhooks.outgoing.enabled` | `false` | Enables asynchronous event delivery to an HTTP/HTTPS endpoint. |
| `webhooks.outgoing.url` | `""` | Destination `https://` URL (or Discord webhook URL when `format: discord`). |
| `webhooks.outgoing.allow-insecure-http` | `false` | Permits plain `http://` URLs (for local or internal services only). |
| `webhooks.outgoing.format` | `json` | Payload format: `json` (structured event object) or `discord` (colored Discord embeds). |
| `webhooks.outgoing.auth.type` | `none` | Auth scheme: `none`, `bearer`, `header`, `basic`, or `hmac-sha256`. |
| `webhooks.outgoing.auth.token` | `""` | Token for `bearer` (`Authorization: Bearer <token>`) or `header` auth. |
| `webhooks.outgoing.auth.header-name` | `X-API-Key` | Custom header name when `auth.type: header`. |
| `webhooks.outgoing.auth.username` | `""` | Username for `basic` auth. |
| `webhooks.outgoing.auth.password` | `""` | Password for `basic` auth. |
| `webhooks.outgoing.auth.secret` | `""` | Shared signing secret for `hmac-sha256` (sends `X-XaliRefer-Timestamp` and `X-XaliRefer-Signature: sha256=<hex>`). |
| `webhooks.outgoing.events` | `[]` | Event filter (empty sends all): `referral_claimed`, `referral_switched`, `referral_completed`, `referral_removed`, `referral_restored`, `referral_reset`, `bonus_changed`, `raffle_drawn`. |
| `webhooks.outgoing.timeout-seconds` | `10` | Per-request HTTP timeout (minimum `1`). |
| `webhooks.outgoing.max-retries` | `3` | Retry count (`0..10`) with exponential backoff on 5xx/network failures and `Retry-After` support on HTTP 429. |

#### Incoming webhooks (`webhooks.incoming`)

| Key | Default | Meaning |
|---|---|---|
| `webhooks.incoming.enabled` | `false` | Starts a lightweight authenticated HTTP API server. |
| `webhooks.incoming.host` | `127.0.0.1` | Bind interface. Keep `127.0.0.1` unless protected by a reverse proxy or firewall. |
| `webhooks.incoming.port` | `8194` | Listening TCP port (`1..65535`). |
| `webhooks.incoming.auth.type` | `bearer` | Required auth method: `bearer`, `header`, `basic`, or `hmac-sha256`. Setting `none` or blank credentials is **refused** on startup. |
| `webhooks.incoming.auth.*` | *(same fields as outgoing)* | Credentials for the chosen auth type. For `hmac-sha256`, sign `v1\n<METHOD>\n<raw-path-and-query>\n<body>`. |
| `webhooks.incoming.max-timestamp-skew-seconds` | `300` | Maximum allowed clock skew for `X-XaliRefer-Timestamp` in `hmac-sha256` mode (minimum `1`). |

Incoming HTTP endpoints:

| Endpoint | Method | Auth | Purpose |
|---|---|---|---|
| `/health` | `GET` | No | Health check (`{"ok":true,"status":"ok"}`). |
| `/refer/profile?player=<name\|uuid>` | `GET` | Yes | Player standing, rank, address, pending count, and referral status. |
| `/refer/online?all=true\|false` | `GET` | Yes | Online players currently associated with referrals. |
| `/refer/leaderboard?period=all&limit=10` | `GET` | Yes | Top referrers for any period (`limit` `1..100`). |
| `/refer/stats` | `GET` | Yes | Aggregate server referral statistics. |
| `/refer/action` | `POST` | Yes | JSON mutations: `give_bonus`, `take_bonus`, `set_bonus`, `redeem`, `set_referrer`, `remove`, `restore`, `reset`. |

---

## Language file (`language/<language>.yml`)

`plugins/XaliRefer/language/en-us.yml` controls all user-visible text. It uses MiniMessage and legacy `&` color formatting together with named, localized placeholders rendered through `SafeFiller`.

- Setting any message line (including optional `footer` or `top.yours`) to `""` omits that line completely.
- Every template in a section (`info`, `top`, `list`, `online`, `pending`, `stats`, `log`) receives the full set of context placeholders for that section, including clickable pagination variables (`{command}`, `{previous_page}`, `{next_page}`).
- `info.address` and `info.address-copy` support MiniMessage `<click:copy_to_clipboard:'{address}'>` and `<hover:show_text:...>` tags out of the box.
- `periods.*` (`day`, `week`, `month`, `year`, `rolling-day`, `rolling-week`, `rolling-month`, `rolling-year`, `all`) controls the localized phrase filled into `{period}` on leaderboards and raffles.
- `words` (`TimeWords`) defines the singular/plural duration words (`second`, `seconds`, `minute`, `minutes`, `hour`, `hours`, `day`, `days`, `separator`) used whenever XaliRefer formats playtime or claim windows.

See [Placeholders](Placeholders#internal-message-placeholders-safefiller) for the complete list of template placeholders per section.

## Velocity configuration

The Velocity plugin (`xali-refer-<version>-velocity.jar`) has **no configuration file of its own**. It automatically reads your proxy's forwarding secret from `VELOCITY_FORWARDING_SECRET` or `velocity.toml` (`forwarding-secret-file` / `forwarding.secret`) and relays join hostnames on `xalirefer:main`.
