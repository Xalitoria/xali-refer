# Commands and Permissions

Players use `/refer` to get their invite link, track friends' progress, and browse leaderboards. Staff use `/refer admin` to check stats, review suspected alts, award bonuses, and draw raffles. All commands run database lookups in the background so they never freeze Paper or Folia.

## Root Command and Aliases

Main command: **`/xalirefer`**

Aliases: **`/refer`**, **`/xrefer`**, **`/referral`**, **`/xreferral`**, **`/ref`**, **`/xref`**, **`/xalireferral`**

Examples below use `/refer`.

## Common Examples

### Player Tasks

- Get your click-to-copy referral address (`<name>.<domain>`): `/refer ip`
- Check your totals, rank, pending count, and active progress: `/refer`
- List players you invited and their progress: `/refer list`
- View this month's top referrers: `/refer top month`
- Open the XaliMenu referral GUI (requires XaliMenu): `/refer menu`

**What you see in-game for `/refer list`:**

```text
XALIREFER > Steve's referrals (1/1)
  Alex - Done
  Jordan - 1 hour, 15 minutes/2 hours
  Sam - Not counted
```

### Staff Tasks

- View overall referral totals and online counts: `/refer admin stats`
- List online players working on an open referral: `/refer admin online`
- Find other accounts sharing an IP address with Steve: `/refer admin log alts Steve`
- See every IP Steve joined from and their referral status: `/refer admin log player Steve`
- See every account seen on an IP address: `/refer admin log ip 203.0.113.42`
- Remove an alt referral from counts and leaderboards: `/refer admin log remove AltAccount`
- Restore a removed referral: `/refer admin log restore InnocentFriend`
- Delete Steve's referral record so they can claim again: `/refer admin reset Steve`
- Draw a weighted raffle winner from this month's referrals: `/refer admin raffle month`

**What you see in-game for `/refer admin stats`:**

```text
XALIREFER > Referral Statistics
Players seen: 412
Referrals: 86 (64 completed, 17 pending, 5 removed)
Online active referrals: 4 (11 total online referred)
Net bonus referrals: 12
```

## Player Commands

All player commands require `xalirefer.use` (enabled for everyone by default).

| Command | Console? | Description |
|---|---|---|
| `/refer` | Player only | Shows your referral address, totals, rank, pending count, and progress. Opens `menu.main` instead when XaliMenu is installed and `menu.open-on-root: true`. |
| `/refer help` | Yes | Lists player commands (plus admin commands if you have `xalirefer.admin`). |
| `/refer info [player]` | Yes *(with `[player]`)* | Shows totals, address, rank, and pending count for yourself or `[player]`. Personal progress shows only when checking yourself. |
| `/refer ip` | Player only | Sends `<name>.<domain>` in chat with click-to-copy formatting. |
| `/refer top [period] [page]` | Yes | Shows the leaderboard for `period` (`all`, `day`, `week`, `month`, `year`, `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year`; default `all`). |
| `/refer list [page]` | Player only | Lists players you invited (newest first) along with their status (`Done`, active progress, or `Not counted`). |
| `/refer menu` | Player only | Opens `menu.main` (default `xalirefer:refer`). Requires XaliMenu and `menu.enabled: true`. |
| `/refer menu top` | Player only | Opens `menu.top` (default `xalirefer:top`). Requires XaliMenu and `menu.enabled: true`. |

## Admin Commands

All `/refer admin ...` commands require `xalirefer.admin` (operators by default). Running `/refer admin` by itself prints admin help.

### Monitoring and Statistics

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin online [page]` | `xalirefer.admin` | Lists visible online players with an open referral. Respects staff vanish. |
| `/refer admin online all [page]` | `xalirefer.admin` | Lists visible online players with any referral (open, completed, or removed). Respects staff vanish. |
| `/refer admin online by <referrer> [page]` | `xalirefer.admin` | Lists visible online players referred by `<referrer>` (any status). Respects staff vanish. |
| `/refer admin pending [page]` | `xalirefer.admin` | Lists all open referrals in the database, closest to completion first. |
| `/refer admin stats` | `xalirefer.admin` | Shows total seen players, completed/pending/removed referrals, visible online counts, and net bonus points. |
| `/refer admin list <player> [page]` | `xalirefer.admin` | Lists every referral credited to `<player>` (newest first). |

### Referrals, Bonuses, and Raffles

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin give <player> [amount]` | `xalirefer.admin` | Adds `amount` (`>= 1`, default `1`) to `<player>`'s bonus referrals. |
| `/refer admin take <player> [amount]` | `xalirefer.admin` | Subtracts `amount` (`>= 1`, default `1`) from `<player>`'s bonus referrals. Bonus can go negative, while displayed total stays `>= 0`. |
| `/refer admin setbonus <player> <amount>` | `xalirefer.admin` | Sets `<player>`'s bonus referrals to any whole number (including `0` or negative numbers). |
| `/refer admin set <player> <referrer>` | `xalirefer.admin` | Sets or switches `<player>`'s referrer. Switching an open referral resets playtime to `0`. Blocks self-referrals, loops (up to 64 hops), completed referrals, and removed referrals. |
| `/refer admin redeem <player>` | `xalirefer.admin` | Finishes `<player>`'s open referral right away without waiting for playtime. Fires events, messages, and `completion.commands`. |
| `/refer admin reset <player>` | `xalirefer.admin` | Permanently deletes `<player>`'s referral record so they can claim a new referrer. Updates the referrer's count if it was already completed. |
| `/refer admin raffle [period]` | `xalirefer.admin` | Refreshes leaderboards and draws a weighted random winner (1 ticket per referral in `period`, default `all`). |

### Configuration, Menus, and Debugging

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin menus reset [refer\|top]` | `xalirefer.admin` | Restores default XaliMenu files (`refer`, `top`, or both) into `plugins/XaliRefer/menus/`, backs up edited files as `.conf.bak`, and refreshes XaliMenu. |
| `/refer admin reload` | `xalirefer.admin` | Reloads `config.yml` and language files, refreshes XaliMenu, restarts Redis and webhooks if changed, and updates leaderboards. Rejects broken configs safely. |
| `/refer admin debug` | `xalirefer.admin` | Toggles detailed debug logging live. |

### Address Log and Alt Review

| Command | Permission(s) | Description |
|---|---|---|
| `/refer admin log player <player> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists every IP address `<player>` joined from (latest first) plus their referral status. |
| `/refer admin log alts <player> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists other accounts sharing an IP with `<player>`, the shared addresses, and each account's referral status. |
| `/refer admin log ip <address> [page]` | `xalirefer.admin`, `xalirefer.log` | Lists every account seen on `<address>`. Quotes around IPv6 addresses (like `"::1"`) are optional and stripped automatically. |
| `/refer admin log remove <player>` | `xalirefer.admin`, `xalirefer.log`, `xalirefer.review` | Removes `<player>`'s referral from counts, leaderboards, placeholders, and raffles, and stops playtime tracking. Does not undo already-run `completion.commands`. |
| `/refer admin log restore <player>` | `xalirefer.admin`, `xalirefer.log`, `xalirefer.review` | Restores a removed referral. Finishes right away if they already reached `playtime.requirement`. |

## Permissions

| Permission | Default | Grants |
|---|---|---|
| `xalirefer.use` | `true` | `/refer`, `help`, `info`, `ip`, `top`, `list`, and `menu`. |
| `xalirefer.admin` | `op` | `/refer admin` commands (`online`, `pending`, `stats`, `give`, `take`, `setbonus`, `set`, `redeem`, `reset`, `list`, `raffle`, `menus`, `reload`, `debug`). |
| `xalirefer.log` | `op` | `/refer admin log player`, `alts`, and `ip` (also needs `xalirefer.admin`). |
| `xalirefer.review` | `op` | `/refer admin log remove` and `restore` (also needs `xalirefer.admin` and `xalirefer.log`). |
| `xalirefer.vanish.bypass` | `op` | Shows vanished staff in `/refer admin online`, `/refer admin stats`, XaliMenu lists, `%xrefer_online_active%`, and tab completion. |

> [!NOTE]
> Because `log` sits under `/refer admin`, staff checking IP logs need both `xalirefer.admin` and `xalirefer.log`, plus `xalirefer.review` to remove or restore referrals.

## Quick LuckPerms Setup

Default player access (`xalirefer.use` is already `true` by default; run only if setting permissions by hand):

```text
/lp group default permission set xalirefer.use true
```

Moderators (referral management and read-only IP/alt logs):

```text
/lp group moderator permission set xalirefer.admin true
/lp group moderator permission set xalirefer.log true
```

Admins (full alt review with remove/restore and vanish visibility):

```text
/lp group admin permission set xalirefer.admin true
/lp group admin permission set xalirefer.log true
/lp group admin permission set xalirefer.review true
/lp group admin permission set xalirefer.vanish.bypass true
```

> [!WARNING]
> Only give `xalirefer.admin` to trusted staff — it allows changing bonus points, finishing referrals manually, resetting records, running raffles, and reloading configs.
