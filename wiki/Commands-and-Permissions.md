# Commands and Permissions

All commands are registered through Paper's Brigadier API and run database queries asynchronously off the region/main thread, making them fully Folia-safe.

## Root command and aliases

Canonical command: **`/xalirefer`**

Aliases: **`/refer`**, **`/xrefer`**, **`/referral`**, **`/xreferral`**, **`/ref`**, **`/xref`**, **`/xalireferral`**

Examples below use `/refer` for brevity.

---

## Player commands

All player commands require `xalirefer.use` (granted to everyone by default).

| Command | Console? | Description |
|---|---|---|
| `/refer` | Player only | Shows your referral address, referral totals, leaderboard rank, pending count, and your own referral progress. When XaliMenu is installed and `menu.open-on-root: true`, opens `menu.main` instead. |
| `/refer help` | Yes | Displays available player commands (and admin commands if the sender has `xalirefer.admin`). |
| `/refer info [player]` | Yes *(when `[player]` given)* | Shows referral standing, address, rank, and pending count for yourself or `[player]`. Your own referral progress is shown only when viewing yourself. |
| `/refer ip` | Player only | Sends your personal referral address (`<name>.<domain>`) with click-to-copy MiniMessage formatting. |
| `/refer top [period] [page]` | Yes | Displays the paginated referral leaderboard for `period` (`all`, `day`, `week`, `month`, `year`, `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year`; defaults to `all`). |
| `/refer list [page]` | Player only | Lists the players you have referred (newest first) with each player's status (`Done`, active progress, or `Not counted`). |
| `/refer menu` | Player only | Opens the configured main referral menu (`menu.main`, default `xalirefer:refer`). Requires XaliMenu and `menu.enabled: true`. |
| `/refer menu top` | Player only | Opens the configured leaderboard menu (`menu.top`, default `xalirefer:top`). Requires XaliMenu and `menu.enabled: true`. |

---

## Admin commands

All `/refer admin ...` subcommands require `xalirefer.admin` (operators by default). Running `/refer admin` with no subcommand prints the full help listing.

### Monitoring & statistics

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin online [page]` | `xalirefer.admin` | Lists visible online players currently working toward an open referral. Respects staff vanish. |
| `/refer admin online all [page]` | `xalirefer.admin` | Lists all visible online players who have any referral record (open, completed, or removed). Respects staff vanish. |
| `/refer admin online by <referrer> [page]` | `xalirefer.admin` | Lists visible online players referred by `<referrer>` (any status). Respects staff vanish. |
| `/refer admin pending [page]` | `xalirefer.admin` | Lists all open/pending referrals across the database, ordered closest to completion first (highest playtime, then oldest). |
| `/refer admin stats` | `xalirefer.admin` | Displays aggregate statistics: total players seen, total/completed/pending/removed referrals, visible online active/total referred players, and net bonus points. |
| `/refer admin list <player> [page]` | `xalirefer.admin` | Lists all referrals credited to `<player>` (newest first). |

### Managing referrals, bonuses, and raffles

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin give <player> [amount]` | `xalirefer.admin` | Adds `amount` (integer `>= 1`, default `1`) to `<player>`'s bonus referrals. |
| `/refer admin take <player> [amount]` | `xalirefer.admin` | Subtracts `amount` (integer `>= 1`, default `1`) from `<player>`'s bonus referrals. Bonus may go negative; displayed total stays `>= 0`. |
| `/refer admin setbonus <player> <amount>` | `xalirefer.admin` | Sets `<player>`'s bonus referrals directly to any integer (including `0` or negative values). |
| `/refer admin set <player> <referrer>` | `xalirefer.admin` | Manually assigns or switches `<player>`'s referrer. Switching an open referral resets its playtime to `0`. Refuses self-referrals, already completed referrals, and removed referrals. |
| `/refer admin redeem <player>` | `xalirefer.admin` | Immediately completes `<player>`'s open referral regardless of accumulated playtime, firing completion events, notifications, and `completion.commands`. |
| `/refer admin reset <player>` | `xalirefer.admin` | Permanently deletes `<player>`'s referral row from `<prefix>referral` so they can claim a new referral cleanly. If it was completed, the referrer's count updates immediately. |
| `/refer admin raffle [period]` | `xalirefer.admin` | Refreshes leaderboards and draws a weighted random winner (1 ticket per referral in `period`, default `all`). |

### Configuration, menus, and debugging

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin menus reset [refer\|top]` | `xalirefer.admin` | Restores shipped XaliMenu `.conf` files (`refer`, `top`, or both when omitted) into `plugins/XaliRefer/menus/`, backing up modified files as `.conf.bak`, and re-registers the folder with XaliMenu. |
| `/refer admin reload` | `xalirefer.admin` | Reloads `config.yml` and `language/<language>.yml`, re-wires XaliMenu, Redis (if changed), and webhooks (if changed), and refreshes leaderboards. Rejects invalid files safely without replacing active config. |
| `/refer admin debug` | `xalirefer.admin` | Toggles verbose debug logging on or off at runtime. |

### Address log & alt review

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin log player <player> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists IP addresses `<player>` has joined from (latest first, with first/last seen timestamps) plus their current referral status. |
| `/refer admin log alts <player> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists other accounts that joined from any IP address `<player>` used, along with the shared addresses and each account's referral status. |
| `/refer admin log ip <address> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists all accounts seen on `<address>`. Quote IPv6 addresses if needed (for example, `"::1"`). |
| `/refer admin log remove <player>` | `xalirefer.admin`, `xalirefer.log`, `xalirefer.review` | Soft-removes `<player>`'s referral from all counts, leaderboards, placeholders, and raffles. Removed referrals earn no more playtime and cannot complete. Previously executed `completion.commands` are not undone. |
| `/refer admin log restore <player>` | `xalirefer.admin`, `xalirefer.log`, `xalirefer.review` | Restores a removed referral. If it already met `playtime.requirement`, it completes immediately. |

---

## Permissions

| Permission | Default | Grants |
|---|---|---|
| `xalirefer.use` | `true` (everyone) | Access to `/refer`, `/refer help`, `info`, `ip`, `top`, `list`, and `menu`. |
| `xalirefer.admin` | `op` | Access to `/refer admin ...` subcommands (`online`, `pending`, `stats`, `give`, `take`, `setbonus`, `set`, `redeem`, `reset`, `list`, `raffle`, `menus`, `reload`, `debug`). |
| `xalirefer.log` | `op` | Access to `/refer admin log player`, `alts`, and `ip` (requires `xalirefer.admin` as well because `log` is a subcommand of `admin`). |
| `xalirefer.review` | `op` | Access to `/refer admin log remove` and `restore` (requires `xalirefer.admin` and `xalirefer.log` to reach the `admin log` command branch). |
| `xalirefer.vanish.bypass` | `op` | Allows viewing vanished players in `/refer admin online`, `/refer admin stats`, XaliMenu `xalirefer:online` / `xalirefer:referrals`, `%xrefer_online_active%`, and command tab completions (in addition to PremiumVanish / SuperVanish `canSee` permissions). |

> [!NOTE]
> Because `/refer admin log ...` is nested under `admin` in Brigadier, staff reviewing alts need `xalirefer.admin` + `xalirefer.log` (and `xalirefer.review` to remove or restore referrals).
