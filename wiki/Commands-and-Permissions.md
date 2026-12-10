# Commands and Permissions

Commands are registered through Paper's Brigadier API and run database queries asynchronously off the main/region thread (Folia-safe).

## Root command and aliases

Canonical command: **`/xalirefer`**

Aliases: **`/refer`**, **`/xrefer`**, **`/referral`**, **`/xreferral`**, **`/ref`**, **`/xref`**, **`/xalireferral`**

Examples below use `/refer`.

---

## Common command examples

### Player tasks

```text
# Copy your personal referral address (<name>.<domain>)
/refer ip

# Check your totals, rank, pending referrals, and active referral progress
/refer

# List players you referred and their completion progress
/refer list

# View this month's referral leaderboard
/refer top month

# Open the XaliMenu referral hub (requires XaliMenu)
/refer menu
```

### Staff tasks

```text
# List online players currently working toward an open referral
/refer admin online

# Find other accounts sharing an IP address with Steve
/refer admin log alts Steve

# View every IP address Steve joined from and their referral status
/refer admin log player Steve

# View all accounts seen on an IP address
/refer admin log ip 203.0.113.42

# Soft-remove an alt referral from counts, leaderboards, and raffles
/refer admin log remove AltAccount

# Restore a soft-removed referral
/refer admin log restore InnocentFriend

# Delete a player's referral row so they can claim a new referrer cleanly
/refer admin reset Steve

# Draw a weighted raffle winner from this month's completed referrals
/refer admin raffle month
```

---

## Player commands

All player commands require `xalirefer.use` (default: `true`).

| Command | Console? | Description |
|---|---|---|
| `/refer` | Player only | Shows your referral address, totals, rank, pending count, and referral progress. Opens `menu.main` instead when XaliMenu is installed and `menu.open-on-root: true`. |
| `/refer help` | Yes | Lists player commands (and admin commands if sender has `xalirefer.admin`). |
| `/refer info [player]` | Yes *(with `[player]`)* | Shows standing, address, rank, and pending count for yourself or `[player]`. Own referral progress is shown only when viewing yourself. |
| `/refer ip` | Player only | Prints `<name>.<domain>` with click-to-copy MiniMessage formatting. |
| `/refer top [period] [page]` | Yes | Shows paginated leaderboard for `period` (`all`, `day`, `week`, `month`, `year`, `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year`; default `all`). |
| `/refer list [page]` | Player only | Lists players you referred (newest first) with status (`Done`, active progress, or `Not counted`). |
| `/refer menu` | Player only | Opens `menu.main` (default `xalirefer:refer`). Requires XaliMenu and `menu.enabled: true`. |
| `/refer menu top` | Player only | Opens `menu.top` (default `xalirefer:top`). Requires XaliMenu and `menu.enabled: true`. |

---

## Admin commands

All `/refer admin ...` commands require `xalirefer.admin` (default: `op`). `/refer admin` with no subcommand prints admin help.

### Monitoring and statistics

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin online [page]` | `xalirefer.admin` | Lists visible online players with an open referral. Vanish-aware. |
| `/refer admin online all [page]` | `xalirefer.admin` | Lists visible online players with any referral record (open, completed, or removed). Vanish-aware. |
| `/refer admin online by <referrer> [page]` | `xalirefer.admin` | Lists visible online players referred by `<referrer>` (any status). Vanish-aware. |
| `/refer admin pending [page]` | `xalirefer.admin` | Lists all open referrals across the database, ordered closest to completion first (highest playtime, then oldest). |
| `/refer admin stats` | `xalirefer.admin` | Shows aggregate totals: seen players, total/completed/pending/removed referrals, visible online active/total referred players, and net bonus points. |
| `/refer admin list <player> [page]` | `xalirefer.admin` | Lists all referrals credited to `<player>` (newest first). |

### Referrals, bonuses, and raffles

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin give <player> [amount]` | `xalirefer.admin` | Adds `amount` (integer `>= 1`, default `1`) to `<player>`'s bonus referrals. |
| `/refer admin take <player> [amount]` | `xalirefer.admin` | Subtracts `amount` (integer `>= 1`, default `1`) from `<player>`'s bonus referrals. Bonus may go negative; displayed total stays `>= 0`. |
| `/refer admin setbonus <player> <amount>` | `xalirefer.admin` | Sets `<player>`'s bonus referrals to any integer (including `0` or negative values). |
| `/refer admin set <player> <referrer>` | `xalirefer.admin` | Assigns or switches `<player>`'s referrer. Switching an open referral resets playtime to `0`. Refuses self-referrals, completed referrals, and removed referrals. |
| `/refer admin redeem <player>` | `xalirefer.admin` | Immediately completes `<player>`'s open referral regardless of playtime, firing events, notifications, and `completion.commands`. |
| `/refer admin reset <player>` | `xalirefer.admin` | Permanently deletes `<player>`'s row from `<prefix>referral` so they can claim again. Updates the referrer's count if previously completed. |
| `/refer admin raffle [period]` | `xalirefer.admin` | Refreshes leaderboards and draws a weighted winner (1 ticket per referral in `period`, default `all`). |

### Configuration, menus, and debugging

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin menus reset [refer\|top]` | `xalirefer.admin` | Restores shipped XaliMenu `.conf` files (`refer`, `top`, or both) into `plugins/XaliRefer/menus/`, backs up modified files as `.conf.bak`, and re-registers the folder. |
| `/refer admin reload` | `xalirefer.admin` | Reloads `config.yml` and `language/<language>.yml`, re-wires XaliMenu, Redis (if changed), and webhooks (if changed), and refreshes leaderboards. Rejects invalid files safely. |
| `/refer admin debug` | `xalirefer.admin` | Toggles verbose debug logging at runtime. |

### Address log and alt review

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin log player <player> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists IP addresses `<player>` joined from (latest first, with first/last seen) plus referral status. |
| `/refer admin log alts <player> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists other accounts sharing any IP with `<player>`, the shared addresses, and each account's referral status. |
| `/refer admin log ip <address> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists all accounts seen on `<address>`. Quote IPv6 addresses if needed (e.g. `"::1"`). |
| `/refer admin log remove <player>` | `xalirefer.admin`, `xalirefer.log`, `xalirefer.review` | Soft-removes `<player>`'s referral from counts, leaderboards, placeholders, and raffles. Stops further playtime and completion. Does not undo already-run `completion.commands`. |
| `/refer admin log restore <player>` | `xalirefer.admin`, `xalirefer.log`, `xalirefer.review` | Restores a removed referral. Completes immediately if `playtime.requirement` is already met. |

---

## Permissions

| Permission | Default | Grants |
|---|---|---|
| `xalirefer.use` | `true` | `/refer`, `help`, `info`, `ip`, `top`, `list`, and `menu`. |
| `xalirefer.admin` | `op` | `/refer admin` subcommands (`online`, `pending`, `stats`, `give`, `take`, `setbonus`, `set`, `redeem`, `reset`, `list`, `raffle`, `menus`, `reload`, `debug`). |
| `xalirefer.log` | `op` | `/refer admin log player`, `alts`, and `ip` (also requires `xalirefer.admin`). |
| `xalirefer.review` | `op` | `/refer admin log remove` and `restore` (also requires `xalirefer.admin` and `xalirefer.log`). |
| `xalirefer.vanish.bypass` | `op` | Shows vanished players in `/refer admin online`, `/refer admin stats`, XaliMenu `xalirefer:online` / `xalirefer:referrals`, `%xrefer_online_active%`, and tab completions (in addition to PremiumVanish / SuperVanish `canSee` permissions). |

> [!NOTE]
> Because `log` is nested under `admin` in Brigadier, staff checking IP logs require `xalirefer.admin` and `xalirefer.log`, plus `xalirefer.review` to remove or restore referrals.

## Quick LuckPerms setup

```text
# Default player access (already true by default; run only if managing nodes explicitly)
lp group default permission set xalirefer.use true

# Staff with referral management and read-only IP/alt log access
lp group moderator permission set xalirefer.admin true
lp group moderator permission set xalirefer.log true

# Admins with full alt review (remove/restore) and vanish visibility
lp group admin permission set xalirefer.admin true
lp group admin permission set xalirefer.log true
lp group admin permission set xalirefer.review true
lp group admin permission set xalirefer.vanish.bypass true
```

> [!WARNING]
> Grant `xalirefer.admin` only to trusted staff; it permits bonus edits, manual redemptions, resets, raffles, and reloads.
