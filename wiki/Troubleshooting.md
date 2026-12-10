# Troubleshooting

Enable debug logging with `/refer admin debug` (or `debug: true` in `plugins/XaliRefer/config.yml`) before reproducing a problem. Debug output logs received hostnames, forwarding-secret reads, playtime credits, completion commands, and Redis events.

---

## XaliRefer disables on startup

### Missing XaliPlaytime

**Problem**: Startup logs `XaliPlaytime is not enabled, and it counts the playtime of referrals; disabling.`

**Fix**:
1. Install [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) on every Paper/Folia server running XaliRefer.
2. Inspect earlier console lines to verify XaliPlaytime did not fail to load due to its own config or database error.

### Invalid configuration or database failure

**Problem**: Startup logs `The configuration is wrong; disabling.` (naming the invalid key, e.g. `playtime.requirement must be more than 0s` or `domain must be a host name`) or `Failed to connect to the database; disabling.`

**Fix**:
1. Verify durations (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) use valid units (`d`, `h`, `m`, `s`) and that `playtime.requirement` and `leaderboard.refresh` are greater than `0s`.
2. For MariaDB, set `database.type` to **`mariadb`** (not `mysql`) and keep `database.table-prefix` within `[A-Za-z0-9_]*`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
database:
  type: "mariadb"
  table-prefix: "xalirefer_"
  mysql:
    host: "127.0.0.1"
    port: 3306
    database: "xalirefer"
    username: "xalirefer"
    password: "strong-password"
```

---

## Joining with `<player>.<domain>` does nothing

### Proxy mode mismatch

**Problem**: Standalone server logs a missing-forwarding warning and ignores join hostnames, or Velocity network does not pass hostnames to Paper.

**Fix**:
- **Standalone**: Set `proxy.enabled: false` and restart:

**File:** `plugins/XaliRefer/config.yml`
```yaml
proxy:
  enabled: false
```

- **Velocity**: Keep `proxy.enabled: true`, install `xali-refer-<version>-velocity.jar` on Velocity, and confirm Paper logs `Velocity forwarding found: referral addresses are read from the proxy plugin`.

### Domain, nested subdomain, or reserved name

**Problem**: Hostname is ignored silently or returns `referral.unknown-referrer`.

**Fix**:
- Match `domain` to the exact base domain (e.g. `example.com` for `alice.example.com`).
- Confirm the referrer's name is not in `referral.reserved` (`www`, `play`, `mc` by default).
- Nested labels (`alice.play.example.com` when `domain: example.com`) are ignored; only one label before `.<domain>` matching `[a-z0-9_]{1,24}` is accepted.
- Ensure the referrer has joined before (`<prefix>player` or Paper's `hasPlayedBefore()`).

### Already connected, expired window, or lock-in

**Problem**: Switching backend servers does not claim a referral, or the player gets `referral.too-late` / `referral.locked`.

**Fix**:
- Behind Velocity, the relay sends the virtual host **only on initial connect** (`previousServer == null`). Disconnect and reconnect via `<player>.<domain>`.
- If `referral.window` (default `1d`) has expired, set `referral.window: "0s"` to remove the limit or run `/refer admin set <player> <referrer>`.
- If `referral.lock-in: true` blocks switching, run `/refer admin set <player> <referrer>` or `/refer admin reset <player>`.

### External DDoS proxy rewrites hostname

**Problem**: Debug logs show a fixed backend hostname (e.g. `backend.internal`) instead of `<player>.<domain>`.

**Fix**: Configure your proxy provider (**TCPShield**, **Cloudflare Spectrum**, etc.) to preserve the original client virtual host in the Minecraft handshake.

---

## Velocity forwarding secret mismatch

**Problem**:
- Velocity logs `Could not read the forwarding secret, so no referral will be relayed`
- Paper logs `proxy.enabled is on, but Velocity forwarding is not set up in config/paper-global.yml, so no referral address will arrive.`
- Debug mode logs `Ignored a message from <player> with a missing or wrong signature`

**Fix**:
1. Verify modern forwarding and secret file in Velocity (or set `VELOCITY_FORWARDING_SECRET`):

**File:** `velocity.toml`
```toml
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"
```

2. Set the exact same secret on every backend Paper/Folia server and restart:

**File:** `config/paper-global.yml`
```yaml
proxies:
  velocity:
    enabled: true
    online-mode: true
    secret: "your-shared-secret"
```

3. Verify system clocks are within **60 seconds** (`SignedFrames` skew limit) via NTP:

```console
user $ timedatectl status
```

*(or `chronyc tracking` when using Chrony)*

---

## Referral is open, but never completes

### AFK time or save flush delay

**Problem**: Progress stalls or sits at `100%` without completing.

**Fix**:
- XaliRefer credits only **active** playtime from [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/). Review XaliPlaytime's `counting.*` AFK settings.
- XaliPlaytime flushes earned time every `counting.save-interval` (default `1m`) and on quit. Wait for the next flush, or trigger immediately with `/xaliplaytime admin save` or `/refer admin redeem <player>`.

### Soft-removed, canceled, or unshared database

**Problem**: Active playtime is accruing in XaliPlaytime, but the referral never finishes.

**Fix**:
- Run `/refer admin log player <player>` or `/refer admin list <referrer>`. If marked `[removed ...]`, restore with `/refer admin log restore <player>`.
- Check ConditionalEvents rules or plugins listening to `net.xalitoria.refer.event.ReferralCompleteEvent` for cancellations.
- On multi-server networks, replace local SQLite (`xalirefer.db`) with one shared MariaDB/MySQL database (see [Installation](Installation#database-setup)).

---

## Alt and shared IP issues

### Alt account was not auto-blocked

**Problem**: Two accounts on the same IP completed a referral.

**Fix**: This is intentional so households and dorm networks are not blocked unfairly. Inspect shared IPs with `/refer admin log alts <player>` and exclude unfair referrals with `/refer admin log remove <player>`.

### Every player shows the same IP

**Problem**: `/refer admin log` records the proxy's IP for all players.

**Fix**: Enable Velocity modern forwarding and check proxy-protocol settings on Velocity, HAProxy, or TCPShield and in `config/paper-global.yml`.

### `/refer admin log` reports "Nothing logged"

**Problem**: No IP records appear.

**Fix**: Confirm `log.enabled: true` in `config.yml` (joins recorded while disabled are not backfilled):

**File:** `plugins/XaliRefer/config.yml`
```yaml
log:
  enabled: true
```

### Permission denied on `remove` or `restore`

**Problem**: Staff with `xalirefer.review` cannot run `/refer admin log remove <player>`.

**Fix**: Grant all three required nodes (`xalirefer.admin`, `xalirefer.log`, and `xalirefer.review`). See [Commands and Permissions](Commands-and-Permissions#quick-luckperms-setup):

```text
lp group admin permission set xalirefer.admin true
lp group admin permission set xalirefer.log true
lp group admin permission set xalirefer.review true
```

---

## Incoming webhook server refuses to start

**Problem**: Enabling `webhooks.incoming` fails on startup or reload.

**Fix**:
- XaliRefer refuses `auth.type: none` and blank credentials. Configure a valid auth scheme and run `/refer admin reload`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
webhooks:
  incoming:
    enabled: true
    host: "127.0.0.1"
    port: 8194
    auth:
      type: "bearer"
      token: "replace-with-a-long-random-token"
```

- For `hmac-sha256`, sign `v1\n<METHOD>\n<raw-path-and-query>\n<body>` (including query parameters) and send `X-XaliRefer-Timestamp` within `max-timestamp-skew-seconds` (default `300`).

---

## Placeholders return empty or stale values

**Problem**: `%xrefer_...%` placeholders appear raw, empty, or outdated.

**Fix**:
- Run `/papi list` and confirm `xrefer` is registered.
- `%xrefer_position%` and `%xrefer_top_*%` refresh every `leaderboard.refresh` (default `5m`) and on local/Redis mutations. Enable [Redis](Configuration#redis) for immediate cross-server updates.
- Offline lookups (`%xrefer_status%`, `%xrefer_playtime%`, `%xrefer_progress%`) return empty on the first call while loading asynchronously in the background.
