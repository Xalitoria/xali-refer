# Network and Domains

XaliRefer recognizes referrals from the address a player types to join your server. This page covers DNS records, how hostnames are parsed, creator join links, single-server vs. Velocity setups, Redis sync, and IP-based alt review.

## Referral Domain Tracking

Every player gets a personal address shaped like `<player>.<domain>` (such as `audizian.example.com` when `domain: "example.com"`). Players can copy their link in game using `/refer ip` or the share button in the XaliMenu GUI.

### DNS Setup

Create a **wildcard DNS record** at your DNS provider so every `<player>.<domain>` points to your proxy or server:

| Type | Host / Name | Target | Purpose |
|---|---|---|---|
| `A` *(or `CNAME`)* | `*` | `<proxy-or-server-IP>` | Routes every `<player>.<domain>` to your Minecraft server or proxy. |
| `A` *(optional)* | `@` / `play` | `<proxy-or-server-IP>` | Keeps your main server address working too. |

> [!NOTE]
> Minecraft sends the exact hostname typed by the player when connecting. Many DNS providers do not support wildcard SRV records (special DNS records that set a custom port for every subdomain), so running on default port `25565` with a wildcard `A` record is the most reliable setup.

> [!WARNING]
> If you use a DDoS-protection proxy (a service that sits in front of your server to filter attacks, like **TCPShield** or **Cloudflare Spectrum**), make sure it forwards the original client hostname and real player IP address. Rewriting the hostname to a fixed backend domain hides `<player>.<domain>` from XaliRefer.

### How Hostnames Are Parsed

When a player connects, XaliRefer cleans and checks the address in five steps:

1. Removes extra spaces and converts everything to lowercase.
2. Strips any `:port` at the end and any trailing dot (`.`).
3. Checks that the address ends with `.<domain>`.
4. Takes the single word directly before `.<domain>` and checks that it looks like a valid Minecraft name (1–24 letters, numbers, or underscores):
   - `Audizian.Example.COM` → `audizian`
   - `audizian.example.com:25565` → `audizian`
   - `audizian.example.com.` → `audizian`
   - `example.com` (main domain only) → ignored
   - `a.b.example.com` (extra dot in front) → ignored
   - `audizian.otherdomain.com` → ignored
5. Silently ignores names listed under `referral.reserved` (default `www`, `play`, `mc`) without sending any chat message.

### Domain Configuration Examples

#### Standard Root Domain (`<player>.example.com`)

Players and creators share `<username>.example.com` (like `alexplays.example.com`):

**File:** `plugins/XaliRefer/config.yml`
```yaml
domain: "example.com"          # Matches <username>.example.com

referral:
  window: "1d"
  lock-in: true
  # Normal subdomains to ignore so players never see "unknown referrer"
  reserved:
    - "www"
    - "play"
    - "mc"
    - "lobby"
    - "eu"
    - "na"
    - "store"
    - "beta"
```

#### Dedicated Creator Subdomain (`<creator>.play.example.com`)

To keep your main root domain separate, add a wildcard DNS record for `*.play` and set `domain` to `play.example.com`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
domain: "play.example.com"     # Matches <creator>.play.example.com

referral:
  window: "2d"                 # 48-hour claim window for incoming viewers
  lock-in: true
  reserved:
    - "www"
    - "mc"
    - "eu"
    - "na"
```

> [!TIP]
> Always put the player's or creator's username **first** (`<creator>.<domain>`). XaliRefer only checks the single label right before `.<domain>`, so extra prefixes like `play.creator.example.com` are ignored when `domain` is `example.com`. Add all non-player subdomains (`lobby`, `eu`, `na`, `store`, `beta`) to `referral.reserved`.

## Deployment Modes

### Single Server

Set `proxy.enabled: false` in `plugins/XaliRefer/config.yml`. Paper or Folia reads the hostname directly when the player logs in, logs their join IP if `log.enabled: true`, and checks whether they claimed a referral.

### Multi-Server Network

Behind Velocity, backend servers only see the proxy connection. Install `xali-refer-<version>-velocity.jar` on Velocity and keep `proxy.enabled: true` on every backend Paper/Folia server.

```text
Player connects to "audizian.example.com"
        │
        ▼
┌───────────────────────────────────────────┐
│ Velocity Proxy (xali-refer-velocity.jar)  │
│  • Reads join address on initial connect  │
│  • Signs message with HMAC-SHA256 + nonce │
│  • Blocks spoofed client messages on      │
│    channel "xalirefer:main"               │
└─────────────────────┬─────────────────────┘
                      │ Plugin message: xalirefer:main
                      ▼
┌───────────────────────────────────────────┐
│ Paper / Folia (xali-refer-paper.jar)      │
│  • Reads Velocity secret from             │
│    config/paper-global.yml                │
│  • Verifies v2 signature, channel, nonce, │
│    60s window, and matching player UUID   │
│  • Registers the referral                 │
└───────────────────────────────────────────┘
```

Security and routing details:

- **First connect only:** Velocity only relays the join address when a player first enters the proxy, not when switching between backend servers.
- **v2 signed messages:** Every message on `xalirefer:main` uses v2 signed frames signed with your Velocity forwarding secret. Each message includes channel binding (locking it to `xalirefer:main`), a random nonce (a one-time random number), and 60-second replay protection.
- **Spoofing protection:** Missing or invalid signatures are dropped silently, and timestamps outside 60 seconds or reused nonces are rejected. Paper also confirms the player UUID matches. Velocity blocks players from sending messages on `xalirefer:main`, and hostnames over 255 characters are ignored.

## Multi-Server Database Sharing

When every backend server connects to the same MariaDB or MySQL database:

- A player can claim a referral on Lobby, earn active playtime on Survival, and complete on Skyblock.
- Playtime updates add safely without overwriting other servers.
- Referrals can only complete **once** across the whole network, even if two servers save at the same instant.
- `completion.commands` run on whichever server finishes the referral.

## Cross-Server Sync with Redis

Point every backend server at the same Redis server and `redis.prefix` (default `xalirefer`) for instant updates across your network:

**File:** `plugins/XaliRefer/config.yml`
```yaml
redis:
  enable: true
  host: "127.0.0.1"
  port: 6379
  username: ""
  password: "redis-password"
  ssl: false
  prefix: "xalirefer"          # Change if separate networks share one Redis server
```

| Feature | Behavior |
|---|---|
| Cache and leaderboard sync | Broadcasts claims, switches, completions, removals, restores, resets, and bonus edits so every server clears affected caches right away. Completions, removals, restores, resets, and bonus edits also refresh leaderboards right away — claims and switches clear caches only. |
| Cross-server completion alerts | If a referral completes on Survival while the referrer is playing on Lobby, Lobby sends them the completion message right away. |
| Shared language sync | Publishes `language/<language>.yml` on Redis startup and `/refer admin reload` (not automatically when you save the file — there is no file watcher). Receiving servers apply updates in memory (newest copy wins) without overwriting files on disk. |

If Redis goes offline, XaliRefer logs one warning, keeps working with the shared database, and automatically reconnects in the background (waiting between 1 second and 30 seconds between tries).

## Alt Policy and IP Logging

XaliRefer **does not auto-block** referrals from shared IP addresses, so siblings, roommates, and dorm players are not punished unfairly.

When `log.enabled: true` (default):

- Every join records the player's IP address along with their first-seen and last-seen times (IPv6 addresses are saved in one standard format so short and full versions match reliably).
- Staff with `xalirefer.admin` and `xalirefer.log` can inspect accounts using `/refer admin log player`, `/refer admin log alts`, and `/refer admin log ip`.
- Staff with `xalirefer.review` can exclude or restore referrals using `/refer admin log remove` and `/refer admin log restore`.

**What you see in-game for `/refer admin log alts Steve`:**

```text
XALIREFER > Steve's alts (1/1)
  AltSteve - last 2026-04-12 18:40 - completed 2026-04-12 18:10 after 2 hours - on 203.0.113.42
  RoommateAlex - last 2026-04-11 21:05 - 45 minutes/2 hours played - on 203.0.113.42
```

> [!NOTE]
> `/refer admin log alts` checks up to `1,000` recent IP sightings per query so shared proxies or mobile carrier networks never overload your database.
