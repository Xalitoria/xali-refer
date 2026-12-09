# Troubleshooting

Run `/refer admin debug` (or set `debug: true` in `plugins/XaliRefer/config.yml`) before reproducing an issue. Debug logs trace every received hostname, forwarding-secret read, playtime credit, completion command, and Redis event.

---

## XaliRefer disables immediately on startup

### Missing XaliPlaytime

**Log message**:
`XaliPlaytime is not enabled, and it counts the playtime of referrals; disabling.`

**Fix**:
1. Install [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki) on every Paper/Folia server running XaliRefer.
2. Check earlier console lines to verify XaliPlaytime itself did not fail to load (for example, due to a database or config error).

### Invalid `config.yml` or database connection failure

**Log messages**:
- `The configuration is wrong; disabling.` (names the offending key such as `playtime.requirement must be more than 0s` or `domain must be a host name`)
- `Failed to connect to the database; disabling.`

**Fix**:
1. Verify duration strings (`referral.window`, `playtime.requirement`, `leaderboard.refresh`) use valid units (`d`, `h`, `m`, `s`) and that `playtime.requirement` and `leaderboard.refresh` are greater than `0s`.
2. If using MariaDB, make sure `database.type` is set to **`mariadb`** (not `mysql`).
3. Verify `database.table-prefix` contains only letters, digits, and underscores (`[A-Za-z0-9_]*`).

---

## Joining with `<player>.<domain>` does nothing

Check these items in order:

1. **Velocity vs. standalone mismatch**:
   - **Behind Velocity**: Ensure `proxy.enabled: true` in `config.yml`, `xali-refer-<version>-velocity.jar` is installed on Velocity, and Paper logged `Velocity forwarding found: referral addresses are read from the proxy plugin`.
   - **Standalone (no Velocity)**: Set `proxy.enabled: false` in `config.yml` and restart. When `proxy.enabled: true` without Velocity forwarding, Paper logs a warning and ignores direct connection hostnames.
2. **Domain or reserved name mismatch**:
   - Confirm `domain` in `config.yml` matches the exact base domain players connect with (for example, `example.com` for `alice.example.com`).
   - Confirm the referrer's username is **not** listed in `referral.reserved` (`www`, `play`, `mc` by default).
   - Multi-level subdomains (`alice.play.example.com`) are ignored—only a single label before `.<domain>` matching `[a-z0-9_]{1,24}` is accepted.
3. **Referrer has never joined**:
   - The referrer must exist in `<prefix>player` or in Paper's offline player cache (`hasPlayedBefore()`). If they have never joined the server, the player sees `referral.unknown-referrer`.
4. **Already on the network**:
   - Behind Velocity, the relay sends the join address **only on initial proxy connect** (`ServerPostConnectEvent` with `previousServer == null`). Switching backend servers does not re-trigger a claim; the player must disconnect and reconnect via `<player>.<domain>`.
5. **Claim window or lock-in**:
   - If the player first joined longer ago than `referral.window` (default `1d`), they receive `referral.too-late`. Set `referral.window: 0s` to remove the time limit, or assign manually with `/refer admin set <player> <referrer>`.
   - If `referral.lock-in: true` (default) and the player already claimed another referrer, they cannot switch without an admin running `/refer admin set` or `/refer admin reset`.
6. **External proxy / DDoS protection (TCPShield, Cloudflare, etc.)**:
   - Enable `/refer admin debug` and check what hostname Velocity or Paper actually sees.
   - If a DDoS proxy or reverse proxy rewrites the Minecraft handshake `serverAddress` to a backend hostname (e.g., `backend.internal` instead of `alice.example.com`), XaliRefer will never see the referrer's subdomain. Configure your proxy provider to pass through the original client virtual host.

---

## Velocity forwarding secret mismatch

**Symptoms**:
- Velocity logs: `Could not read the forwarding secret, so no referral will be relayed`
- Paper logs: `proxy.enabled is on, but Velocity forwarding is not set up in config/paper-global.yml, so no referral address will arrive.`
- With debug on, Paper logs: `Ignored a message from <player> with a missing or wrong signature`

**Fixes**:
1. Confirm `velocity.toml` uses **modern** forwarding (`player-info-forwarding-mode = "modern"`) and points `forwarding-secret-file` to a readable non-blank secret file (or set the `VELOCITY_FORWARDING_SECRET` environment variable).
2. Confirm every backend Paper/Folia server has `proxies.velocity.enabled: true` and the **exact same secret** in `config/paper-global.yml` (`proxies.velocity.secret`). Restart Paper after editing `paper-global.yml`.
3. **Check clock skew**: `SignedFrames` rejects messages whose timestamp differs from the backend server clock by more than **60 seconds**. Synchronize clocks across Velocity and all backend servers with NTP (`timedatectl status` / `chronyc tracking`).

---

## Referral is open, but never completes

1. **Active time vs. AFK time**:
   - XaliRefer only credits **active** playtime reported by [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki). If the player is standing still or flagged by XaliPlaytime's AFK-machine checks, no time accrues. Check XaliPlaytime's `counting.*` settings.
2. **Save interval delay**:
   - XaliPlaytime hands earned time to XaliRefer every `counting.save-interval` (default `1m`) and on player quit. A referral showing `100%` in `/refer` will complete on the next save flush (or immediately when an admin runs `/xaliplaytime admin save` or `/refer admin redeem <player>`).
3. **Soft-removed referral**:
   - Run `/refer admin log player <player>` or `/refer admin list <referrer>`. If the referral is marked `[removed ...]`, it earns no playtime and cannot complete until restored with `/refer admin log restore <player>`.
4. **Canceled by another plugin or ConditionalEvents**:
   - Any listener canceling `ReferralCompleteEvent` prevents completion. Check your ConditionalEvents rules or third-party plugins listening to `net.xalitoria.refer.event.ReferralCompleteEvent`.
5. **Multi-server database not shared**:
   - If Lobby and Survival each use local SQLite (`xalirefer.db`), a referral claimed on Lobby does not exist on Survival. Switch all servers to one shared MariaDB/MySQL database (see [Installation](Installation#database-setup)).

---

## Alt / shared IP questions

- **My alt wasn't blocked automatically**: This is intentional. XaliRefer allows accounts on shared IPs so households are not blocked unfairly. Use `/refer admin log alts <player>` to review shared IP addresses and `/refer admin log remove <player>` to exclude unfair referrals.
- **Everyone shows the same IP in `/refer admin log`**: Your proxy (Velocity, HAProxy, TCPShield) is not forwarding real player IPs. Verify Velocity modern forwarding and proxy-protocol settings on your proxy and Paper (`config/paper-global.yml`).
- **`/refer admin log` says "Nothing logged"**: Confirm `log.enabled: true` in `config.yml`. Existing joins before enabling logging are not backfilled.
- **Permission denied on `/refer admin log remove`**: Staff need `xalirefer.admin`, `xalirefer.log`, **and** `xalirefer.review` to execute `remove` or `restore`.

---

## Incoming webhook server refuses to start

- XaliRefer refuses to bind the incoming HTTP server if `webhooks.incoming.auth.type` is `none` or if the credentials for `bearer`, `header`, `basic`, or `hmac-sha256` are blank. Configure valid credentials and run `/refer admin reload`.
- For `hmac-sha256`, ensure your client signs the exact string `v1\n<METHOD>\n<raw-path-and-query>\n<body>` (including query parameters) and sends `X-XaliRefer-Timestamp` within `max-timestamp-skew-seconds` (default `300`).

---

## Placeholders return empty or stale values

- Confirm **PlaceholderAPI** is installed and run `/papi list` to verify `xrefer` is registered.
- `%xrefer_position%` and `%xrefer_top_*%` update every `leaderboard.refresh` (default `5m`) and immediately after local/Redis mutations. Enable [Redis](Configuration#redis-redis) if you want cross-server mutations reflected immediately on all servers.
- Offline player placeholders (`%xrefer_status%`, `%xrefer_playtime%`, `%xrefer_progress%`) return empty on the very first lookup while the cache loads asynchronously in the background—they never block the server thread.
