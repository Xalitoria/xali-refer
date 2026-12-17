# Network and Domains

XaliRefer spots referrals from the exact server address a player types when joining. This guide covers DNS records, how addresses are read, creator join links, Velocity relay security, Redis sync, and alt review.

## Referral Domain Tracking

Every player gets a personal join address like `<player>.<domain>` (such as `audizian.example.com` when `domain: "example.com"`). Players can copy their link in game with `/refer ip` or the share button in the XaliMenu GUI.

### DNS Setup

Create a **wildcard DNS record** at your DNS provider so every `<player>.<domain>` goes to your proxy or server:

| Type | Host / Name | Target | Purpose |
|---|---|---|---|
| `A` *(or `CNAME`)* | `*` | `<proxy-or-server-IP>` | Routes every `<player>.<domain>` to your Minecraft server or proxy. |
| `A` *(optional)* | `@` / `play` | `<proxy-or-server-IP>` | Keeps your main server address working too. |

> [!NOTE]
> Minecraft sends the exact hostname typed by the player when joining. Many DNS providers do not support wildcard SRV records (special DNS records that pick a custom port for every subdomain). Running on default port `25565` with a wildcard `A` record is the most reliable setup.

> [!WARNING]
> If you use a DDoS-protection proxy (a service in front of your server that filters attacks, like **TCPShield** or **Cloudflare Spectrum**), make sure it forwards the original client hostname and real player IP address. Rewriting the hostname to a fixed internal domain hides `<player>.<domain>` from XaliRefer.

### How Hostnames Are Parsed

When a player connects, XaliRefer cleans and checks the address in five steps:

1. Removes extra spaces and converts everything to lowercase.
2. Strips any `:port` at the end and any trailing dot (`.`).
3. Checks that the address ends with `.<domain>`.
4. Takes the single word right before `.<domain>` and checks that it looks like a valid Minecraft name. XaliRefer accepts usernames from 1 to 24 characters (covering both Java Edition and Bedrock/Floodgate names; letters, digits, and underscores):
   - `Audizian.Example.COM` → `audizian`
   - `audizian.example.com:25565` → `audizian`
   - `audizian.example.com.` → `audizian`
   - `example.com` (main domain only) → ignored
   - `a.b.example.com` (extra dot in front) → ignored
   - `audizian.otherdomain.com` → ignored
5. Silently ignores names listed under `referral.reserved` (default `www`, `play`, `mc`) without sending any chat warning.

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
> Always put the player's or creator's username **first** (`<creator>.<domain>`). XaliRefer only checks the single word right before `.<domain>`, so extra prefixes like `play.creator.example.com` are ignored when `domain` is `example.com`. Add all non-player subdomains (`lobby`, `eu`, `na`, `store`, `beta`) to `referral.reserved`.

## Deployment Modes

### Single Server

Set `proxy.enabled: false` in `plugins/XaliRefer/config.yml`. Paper or Folia reads the join address directly when the player logs in, logs their join IP if `log.enabled: true`, and checks whether they claimed a referral.

### Multi-Server Network

Behind Velocity, backend servers only see the proxy connection. Install `xali-refer-<version>-velocity.jar` on Velocity and keep `proxy.enabled: true` on every backend Paper/Folia server.

Each message carries a secret stamp so nobody can fake it, and each stamp works only once.

```text
Player connects to "audizian.example.com"
        │
        ▼
┌───────────────────────────────────────────────────┐
│ Velocity Proxy (xali-refer-<version>-velocity.jar)│
│  • Reads join address on initial connect          │
│  • Adds secret stamp (HMAC-SHA256) + one-time ID  │
│  • Blocks fake player messages on "xalirefer:main"│
└─────────────────────────┬─────────────────────────┘
                          │ Plugin message: xalirefer:main
                          ▼
┌───────────────────────────────────────────────────┐
│ Paper / Folia (xali-refer-<version>-paper.jar)    │
│  • Reads Velocity secret from paper-global.yml    │
│  • Checks secret stamp, channel, one-time ID,     │
│    60s timer, and matching player UUID            │
│  • Registers the referral                         │
└───────────────────────────────────────────────────┘
```

Security and routing details:

- **First connect only:** Velocity sends the join address only when a player first enters the proxy, not when switching between backend servers.
- **Tamper-proof signed messages:** Under the hood, `xalirefer:main` uses v2 signed frames stamped with your Velocity forwarding secret (HMAC-SHA256). Each frame includes **channel binding** (locking the stamp to `xalirefer:main`), a random **nonce** (a one-time random ID), and a 60-second time limit.
- **Spoofing protection:** Missing or bad stamps are dropped quietly. Messages older than 60 seconds or reusing an old nonce are rejected. Paper also confirms the player UUID matches, Velocity blocks players from sending messages on `xalirefer:main`, and hostnames over 255 characters are ignored.

## Multi-Server Database Sharing

When every backend server shares one MariaDB or MySQL database:

- A player can claim a referral on Lobby, earn active playtime on Survival, and complete on Skyblock.
- Playtime saves add up safely without servers overwriting each other.
- Referrals can only finish **once** across the whole network, even if two servers save at the same moment.
- `completion.commands` run on whichever server finishes the referral.

## Cross-Server Sync with Redis

**Redis** is an optional fast shared memory server that lets your Minecraft servers send quick updates to each other. Point every backend server at the same Redis server and `redis.prefix` (default `xalirefer`):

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
| Cache and leaderboard sync | Broadcasts claims, switches, completions, removals, restores, resets, and bonus edits so every server clears old cached data right away. Completions, removals, restores, resets, and bonus edits also rebuild leaderboards right away — claims and switches clear caches only. |
| Cross-server completion alerts | If a referral completes on Survival while the referrer is playing on Lobby, Lobby sends them the completion message right away. |
| Shared language sync | Shares `language/<language>.yml` on Redis startup and `/refer admin reload` (not when you simply save the file — there is no file watcher). Other servers apply updates in memory (newest copy wins) without editing files on disk. |

If Redis goes offline, XaliRefer logs one warning, keeps working with the shared database, and reconnects automatically in the background (waiting 1 to 30 seconds between tries).

## Alt Policy and IP Logging

XaliRefer **does not auto-block** referrals from shared IP addresses, so siblings, roommates, and dorm players are never punished unfairly.

When `log.enabled: true` (default):

- Every join records the player's IP address plus their first-seen and last-seen times (IPv6 addresses are stored in one standard format so short and full spellings always match).
- Staff with `xalirefer.admin` and `xalirefer.log` can inspect accounts using `/refer admin log player`, `/refer admin log alts`, and `/refer admin log ip`.
- Staff with `xalirefer.review` can remove or restore referrals using `/refer admin log remove` and `/refer admin log restore`.

**What you see in-game for `/refer admin log alts Steve`:**

```text
XALIREFER > Steve's alts (1/1)
  AltSteve - last 2026-04-12 18:40 - completed 2026-04-12 18:10 after 2 hours - on 203.0.113.42
  RoommateAlex - last 2026-04-11 21:05 - 45 minutes/2 hours played - on 203.0.113.42
```

> [!NOTE]
> `/refer admin log alts` checks up to `1,000` recent IP sightings per lookup so shared proxies or mobile carrier networks never overload your database.
