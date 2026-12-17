# Troubleshooting

Quick fixes for the most common XaliRefer problems. Turn on debug logging with `/refer admin debug` (or `debug: true` in `plugins/XaliRefer/config.yml`) before testing. Debug mode prints incoming addresses, forwarding checks, playtime credits, reward commands, and Redis events.

## Startup Failures

### Missing XaliPlaytime

**Why this happens:** XaliRefer depends on [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) to count active playtime. It disables itself if XaliPlaytime is missing or failed to start (`XaliPlaytime is not enabled, and it counts the playtime of referrals; disabling.`).

**How to fix it:**

1. Install XaliPlaytime on every Paper or Folia server running XaliRefer.
2. Scroll up in your startup log and verify XaliPlaytime started cleanly with no config or database errors.

### Invalid Configuration or Database Connection Error

**Why this happens:** A time setting, domain, or database option is wrong (`The configuration is wrong; disabling.`), or the database refused the connection (`Failed to connect to the database; disabling.`).

**How to fix it:**

1. Check that time settings (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) use valid units (`d`, `h`, `m`, `s`). Both `playtime.requirement` and `leaderboard.refresh` must be greater than `0s`.
2. On MariaDB, set `database.type` to **`mariadb`** (not `mysql`). Keep `database.table-prefix` limited to letters, digits, and underscores:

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

## Join Addresses Ignored

### Proxy Mode Does Not Match Your Setup

**Why this happens:** `proxy.enabled` defaults to `true`. On a single server without Velocity, XaliRefer waits for proxy messages that never come. Behind Velocity with `proxy.enabled: false`, Paper sees only the proxy connection instead of what the player typed.

**How to fix it:**

- **Single server:** Set `proxy.enabled: false` and restart:

  **File:** `plugins/XaliRefer/config.yml`
  ```yaml
  proxy:
    enabled: false
  ```

- **Velocity network:** Keep `proxy.enabled: true`, install `xali-refer-<version>-velocity.jar` on Velocity, and check that Paper logs `Velocity forwarding found: referral addresses are read from the proxy plugin`.

### Wrong Domain, Extra Subdomain, or Reserved Name

**Why this happens:** XaliRefer only accepts one valid username right before `.<domain>` (like `alice.example.com`). It also ignores names in `referral.reserved`, and the referrer must have joined the server before.

**How to fix it:**

- Match `domain` to your exact base domain (like `example.com` for `alice.example.com`).
- Make sure the referrer's name is not inside `referral.reserved` (`www`, `play`, `mc` by default).
- Skip extra prefixes like `alice.play.example.com` unless `domain` is set to `play.example.com`.
- Make sure the referrer has logged into your server at least once.

### Already Connected, Expired Window, or Lock-In

**Why this happens:** Behind Velocity, the join address is sent only when a player first enters the proxy — not when switching servers. Players are also blocked if their claim window (`referral.window`, default `1d`) ended or if `referral.lock-in: true` stops them from switching referrers.

**How to fix it:**

- Ask the player to disconnect completely and rejoin using `<player>.<domain>`.
- If `referral.window` is too short, raise it (or set `"0s"` to remove the limit), or set the referral manually with `/refer admin set <player> <referrer>`.
- To override lock-in for one player, run `/refer admin set <player> <referrer>` or `/refer admin reset <player>`.

### External DDoS Proxy Rewrites the Hostname

**Why this happens:** Debug logs show a fixed internal name (like `backend.internal`) instead of `<player>.<domain>`. An outside proxy replaced the opening connection info carrying the typed server address.

**How to fix it:** Update your proxy provider (**TCPShield**, **Cloudflare Spectrum**, etc.) to pass through the player's original server address and real IP.

## Velocity Forwarding Mismatch

### Proxy Relay Rejects or Drops Join Addresses

**Why this happens:** Velocity and Paper do not share the exact same modern forwarding secret. This also happens if server clocks are more than **60 seconds** apart, making signed relay messages expire before arrival.

**How to fix it:**

1. Confirm modern forwarding and the secret file in Velocity (or set `VELOCITY_FORWARDING_SECRET`):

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

3. Make sure both machines sync their clocks automatically with NTP (automatic network time sync) so they stay within 60 seconds:

   ```bash
   timedatectl status
   ```

## Referrals Not Completing

### Progress Stalls or Sits at `100%`

**Why this happens:** XaliRefer only counts **active** playtime from [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/). XaliPlaytime saves earned playtime every `counting.save-interval` (default `1m`) and when a player quits.

**How to fix it:** Check XaliPlaytime's `counting.*` AFK rules, wait for the next save, or run `/xaliplaytime admin save` or `/refer admin redeem <player>` to finish it right away.

### Playtime Increases, but the Referral Never Finishes

**Why this happens:** Staff may have removed the referral, or another plugin (like ConditionalEvents) canceled the completion. On a multi-server network, servers may also be using separate local SQLite files instead of one shared database.

**How to fix it:**

- Check `/refer admin log player <player>` or `/refer admin list <referrer>`. If it shows `[removed ...]`, run `/refer admin log restore <player>`.
- Check ConditionalEvents rules or custom plugins listening to `ReferralCompleteEvent`.
- On multi-server networks, switch from SQLite to one shared MariaDB or MySQL database (see [Installation](Installation#database-setup)).

## Alt and Shared IP Logs

### Alt Accounts Were Not Blocked Automatically

**Why this happens:** XaliRefer lets players on the same IP join and earn referrals on purpose, so siblings, roommates, and dorm players are not punished unfairly.

**How to fix it:** Review shared IPs with `/refer admin log alts <player>` and remove unfair referrals with `/refer admin log remove <player>`.

### Every Player Shows the Same IP Address

**Why this happens:** Your proxy is not passing real player IPs to Paper, so `/refer admin log` sees only the proxy's own IP.

**How to fix it:** Turn on Velocity modern forwarding and check your proxy-protocol settings (the feature that passes each player's real IP through a proxy) on Velocity, HAProxy, or TCPShield and in `config/paper-global.yml`.

### `/refer admin log` Says "Nothing Logged"

**Why this happens:** IP logging is off in `config.yml`, or players joined before it was turned on.

**How to fix it:** Confirm `log.enabled: true` in `config.yml` and reload (older joins from when logging was off cannot be filled in later):

**File:** `plugins/XaliRefer/config.yml`
```yaml
log:
  enabled: true
```

### Permission Denied on `remove` or `restore`

**Why this happens:** Staff need all three permissions (`xalirefer.admin`, `xalirefer.log`, and `xalirefer.review`) to remove or restore referrals.

**How to fix it:** Grant all three permissions in LuckPerms:

```text
/lp group admin permission set xalirefer.admin true
/lp group admin permission set xalirefer.log true
/lp group admin permission set xalirefer.review true
```

## Webhooks and Placeholders

### Incoming Webhook Server Refuses to Start

**Why this happens:** XaliRefer refuses `webhooks.incoming.auth.type: none` and empty passwords so your server API is never left wide open.

**How to fix it:** Set up `bearer`, `header`, `basic`, or `hmac-sha256` with non-empty credentials and run `/refer admin reload`:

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

### Signed (`hmac-sha256`) Incoming Requests Return `401 Unauthorized`

**Why this happens:** A signed request proves your app really sent it using a secret stamp computed from the current time and message. It fails if:

- The signed text is missing the `<timestamp>.v1` prefix, or the path/query string does not match the exact URL.
- The timestamp has leading zeros, or your clocks are further apart than `max-timestamp-skew-seconds` (default `300s`).
- You sent the exact same `(timestamp, signature)` pair twice — each signed request works **only once**.

**How to fix it:**

1. Sign this exact UTF-8 string using `webhooks.incoming.auth.secret`:

   ```text
   <timestamp>.v1\n<METHOD>\n<TARGET>\n<BODY>
   ```

2. Send that millisecond timestamp in `X-XaliRefer-Timestamp` and `sha256=<lowercase hex>` in `X-XaliRefer-Signature`.
3. Create a fresh timestamp for every request and keep both machines synced with automatic time sync (NTP).

### Placeholders Appear Raw, Empty, or Out of Date

**Why this happens:** PlaceholderAPI has not registered `xrefer`, leaderboards are waiting for their next refresh, or an offline player's data is still loading in the background.

**How to fix it:**

- Run `/papi list` and confirm `xrefer` is listed.
- Check what refreshes when for `%xrefer_position%` and `%xrefer_top_*%`:
  - **Every `leaderboard.refresh` (default `5m`) and at midnight:** All leaderboards reload from the database.
  - **Right away (local or over [Redis](Configuration#redis)):** Completions, bonus edits, removals, restores, and resets clear cached player data **and** rebuild leaderboards immediately.
  - **Cache only (over Redis):** New claims and switches clear cached player data without rebuilding leaderboards.
- Offline lookups (`%xrefer_status%`, `%xrefer_playtime%`, `%xrefer_progress%`) show blank on the very first check while loading in the background, then fill in right after.
