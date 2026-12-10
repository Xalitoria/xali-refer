# Troubleshooting

Turn on debug logging with `/refer admin debug` (or `debug: true` in `plugins/XaliRefer/config.yml`) before testing a problem. Debug mode logs incoming hostnames, forwarding checks, playtime credits, reward commands, and Redis events.

## Startup Failures

### Missing XaliPlaytime

**Why this happens:** XaliRefer relies on [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) to measure active playtime, so it disables itself if XaliPlaytime is not enabled (`XaliPlaytime is not enabled, and it counts the playtime of referrals; disabling.`).

**How to fix it:**

1. Install XaliPlaytime on every Paper or Folia server running XaliRefer.
2. Scroll up in your startup log to make sure XaliPlaytime did not disable itself due to its own config or database error.

### Invalid Configuration or Database Connection Error

**Why this happens:** A duration, domain, or database setting is invalid (`The configuration is wrong; disabling.`), or the database rejected the connection (`Failed to connect to the database; disabling.`).

**How to fix it:**

1. Check that duration keys (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) use valid units (`d`, `h`, `m`, `s`) and that `playtime.requirement` and `leaderboard.refresh` are greater than `0s`.
2. On MariaDB, set `database.type` to **`mariadb`** (not `mysql`) and keep `database.table-prefix` limited to letters, digits, and underscores:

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

**Why this happens:** `proxy.enabled` defaults to `true`. On a standalone server without Velocity, XaliRefer waits for proxy messages that never arrive. On a Velocity network with `proxy.enabled: false`, Paper only sees the proxy connection instead of the player's typed address.

**How to fix it:**

- **Standalone server:** Set `proxy.enabled: false` and restart:

  **File:** `plugins/XaliRefer/config.yml`
  ```yaml
  proxy:
    enabled: false
  ```

- **Velocity network:** Keep `proxy.enabled: true`, install `xali-refer-<version>-velocity.jar` on Velocity, and confirm Paper logs `Velocity forwarding found: referral addresses are read from the proxy plugin`.

### Wrong Domain, Extra Subdomain, or Reserved Name

**Why this happens:** XaliRefer only accepts one valid username directly in front of `.<domain>` (like `alice.example.com`). It also ignores names in `referral.reserved`, and the referrer must have played on the server before.

**How to fix it:**

- Match `domain` to your exact base domain (like `example.com` for `alice.example.com`).
- Make sure the referrer's name is not inside `referral.reserved` (`www`, `play`, `mc` by default).
- Avoid extra nested prefixes like `alice.play.example.com` unless `domain` is set to `play.example.com`.
- Make sure the referrer has joined your server at least once.

### Already Connected, Expired Window, or Lock-In

**Why this happens:** Behind Velocity, the join address is only sent when a player first enters the proxy — not when switching servers. Players can also be blocked if `referral.window` (default `1d`) already expired or `referral.lock-in: true` prevents switching referrers.

**How to fix it:**

- Ask the player to disconnect completely and reconnect using `<player>.<domain>`.
- If `referral.window` is too short, raise it (or set `"0s"` to disable the limit), or assign the referral manually with `/refer admin set <player> <referrer>`.
- To override lock-in for one player, run `/refer admin set <player> <referrer>` or `/refer admin reset <player>`.

### External DDoS Proxy Rewrites the Hostname

**Why this happens:** Debug logs show a fixed internal hostname (like `backend.internal`) instead of `<player>.<domain>`. An upstream proxy rewrote the Minecraft handshake (the opening message carrying the typed address).

**How to fix it:** Update your proxy provider (**TCPShield**, **Cloudflare Spectrum**, etc.) to preserve the original client hostname and real player IP.

## Velocity Forwarding Mismatch

### Proxy Relay Rejects or Drops Join Addresses

**Why this happens:** Velocity and Paper do not share the exact same modern forwarding secret. This also happens if server clocks differ by more than **60 seconds**, causing signed relay messages to fail validation.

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

3. Verify both machines' system clocks are synced via NTP (automatic network time sync) within 60 seconds:

   ```bash
   timedatectl status
   ```

## Referrals Not Completing

### Progress Stalls or Sits at `100%`

**Why this happens:** XaliRefer only credits **active** playtime from [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/), and XaliPlaytime saves earned playtime every `counting.save-interval` (default `1m`) and on quit.

**How to fix it:** Check XaliPlaytime's `counting.*` AFK rules, wait for the next save cycle, or run `/xaliplaytime admin save` or `/refer admin redeem <player>` to complete it right away.

### Playtime Increases, but the Referral Never Finishes

**Why this happens:** Staff may have removed the referral, or another plugin (like ConditionalEvents) canceled the completion. On a multi-server network, servers might also be using separate local SQLite files instead of one shared database.

**How to fix it:**

- Check `/refer admin log player <player>` or `/refer admin list <referrer>`. If it shows `[removed ...]`, run `/refer admin log restore <player>`.
- Check ConditionalEvents rules or custom plugins listening to `ReferralCompleteEvent`.
- On multi-server networks, switch from SQLite to one shared MariaDB or MySQL database (see [Installation](Installation#database-setup)).

## Alt and Shared IP Logs

### Alt Accounts Were Not Blocked Automatically

**Why this happens:** XaliRefer intentionally lets players on the same IP join and earn referrals so households, roommates, and dorm networks are not blocked unfairly.

**How to fix it:** Review shared IPs with `/refer admin log alts <player>` and remove unfair referrals with `/refer admin log remove <player>`.

### Every Player Shows the Same IP Address

**Why this happens:** Your proxy is not forwarding real player IPs to Paper, so `/refer admin log` sees only the proxy's address.

**How to fix it:** Turn on Velocity modern forwarding and check your proxy-protocol settings (which pass each player's real IP through a proxy). Verify them on Velocity, HAProxy, or TCPShield and in `config/paper-global.yml`.

### `/refer admin log` Says "Nothing Logged"

**Why this happens:** IP logging is disabled in `config.yml`, or players joined before it was turned on.

**How to fix it:** Confirm `log.enabled: true` in `config.yml` and reload (past joins from when logging was off will not be added):

**File:** `plugins/XaliRefer/config.yml`
```yaml
log:
  enabled: true
```

### Permission Denied on `remove` or `restore`

**Why this happens:** Staff need all three permissions (`xalirefer.admin`, `xalirefer.log`, and `xalirefer.review`) to remove or restore referrals.

**How to fix it:** Grant all three nodes in LuckPerms:

```text
/lp group admin permission set xalirefer.admin true
/lp group admin permission set xalirefer.log true
/lp group admin permission set xalirefer.review true
```

## Webhooks and Placeholders

### Incoming Webhook Server Refuses to Start

**Why this happens:** XaliRefer rejects `webhooks.incoming.auth.type: none` and blank credentials so your server API is never left unprotected.

**How to fix it:** Configure `bearer`, `header`, `basic`, or `hmac-sha256` with non-empty credentials and run `/refer admin reload`:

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

### HMAC-SHA256 Incoming Requests Return `401 Unauthorized`

**Why this happens:** The signed string may be missing the `<timestamp>.v1` prefix, or the request target may not match the exact raw path and query string. It also fails if the timestamp has leading zeros, clocks differ by more than `max-timestamp-skew-seconds` (default `300`), or the same `(timestamp, signature)` pair was sent twice (replayed requests are blocked).

**How to fix it:**

1. Sign this exact UTF-8 string using `webhooks.incoming.auth.secret`:

   ```text
   <timestamp>.v1\n<METHOD>\n<TARGET>\n<BODY>
   ```

2. Send that millisecond timestamp in `X-XaliRefer-Timestamp` and `sha256=<lowercase hex>` in `X-XaliRefer-Signature`.
3. Generate a fresh timestamp for every request and keep clocks synced with NTP.

### Placeholders Appear Raw, Empty, or Out of Date

**Why this happens:** PlaceholderAPI has not registered `xrefer`, leaderboards are waiting for the next refresh cycle, or an offline player's data is still loading in the background.

**How to fix it:**

- Run `/papi list` and confirm `xrefer` appears in the list.
- Remember `%xrefer_position%` and `%xrefer_top_*%` update every `leaderboard.refresh` (default `5m`) and immediately on local or Redis completion, bonus, removal, restore, and reset updates (Redis claims and switches clear caches only). Enable [Redis](Configuration#redis) for instant cross-server updates.
- Offline lookups (`%xrefer_status%`, `%xrefer_playtime%`, `%xrefer_progress%`) return blank on the very first check while loading in the background, then display normally right after.
