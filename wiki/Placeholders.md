# Placeholders

Show referral links, counts, progress bars, and top referrers on scoreboards, holograms, chat hovers, and menus. XaliRefer offers placeholders in three places: **PlaceholderAPI** (`%xrefer_...%`), **XaliMenu**, and **language files** (`plugins/XaliRefer/language/<language>.yml`).

## PlaceholderAPI (`%xrefer_...%`)

When **PlaceholderAPI** is installed, XaliRefer automatically registers the **`xrefer`** expansion (`%xrefer_<key>%`). It stays registered after `/papi reload`.

How caching works (so placeholders never lag your server):

- **Memory-only reads:** Every placeholder reads from memory instead of waiting on the database.
- **On join:** A player's own referral record and standing load automatically when they join.
- **First request:** Pending counts (`%xrefer_pending%`) and referrer lists (`xalirefer:referrals`) load in the background the first time they are requested.
- **Updates:** Values update right away after local changes and refresh in the background once they are 15 seconds old. Leaderboard placeholders (`position*`, `top_*`) read from the cached leaderboard.

### Usage Examples

#### Scoreboard / TAB Sidebar

**File:** `plugins/TAB/config.yml` (excerpt)
```yaml
scoreboards:
  default:
    title: "&d&lSERVER"
    lines:
      - "&d&lREFERRALS"
      - "&7Address: &f%xrefer_address%"
      - "&7Total: &d%xrefer_count% &8(#%xrefer_position%)"
      - "&7Pending: &e%xrefer_pending%"
      - "&7Progress: &a%xrefer_progress%%"
      - "&8(%xrefer_playtime_formatted% / %xrefer_required_formatted%)"
```

**What you see in-game:**

```text
REFERRALS
Address: Steve.example.com
Total: 12 (#3)
Pending: 2
Progress: 62%
(1 hour, 15 minutes / 2 hours)
```

#### Monthly Leaderboard Hologram

**File:** `plugins/DecentHolograms/holograms/refer-monthly.yml` (excerpt)
```yaml
lines:
  - "&d&lTop Referrers (This Month)"
  - "&7&m-------------------------"
  - "&6#1 &f%xrefer_top_month_1_name% &7- &d%xrefer_top_month_1_count%"
  - "&f#2 &f%xrefer_top_month_2_name% &7- &d%xrefer_top_month_2_count%"
  - "&c#3 &f%xrefer_top_month_3_name% &7- &d%xrefer_top_month_3_count%"
  - "&7#4 &f%xrefer_top_month_4_name% &7- &d%xrefer_top_month_4_count%"
  - "&7#5 &f%xrefer_top_month_5_name% &7- &d%xrefer_top_month_5_count%"
  - "&7Run &f/refer ip &7for your link"
```

**What you see in-game:**

```text
Top Referrers (This Month)
-------------------------
#1 Alice - 14
#2 Bob - 9
#3 Steve - 6
#4 Alex - 4
#5 Sam - 2
Run /refer ip for your link
```

#### Chat Hover Tooltip

**File:** `plugins/XaliChat/config.yml` (excerpt)
```yaml
hover:
  - "&d%player_name%"
  - "&7Referrals: &f%xrefer_count% &8(#%xrefer_position%)"
  - "&7Referred by: &f%xrefer_referrer%"
```

**What you see in-game:**

```text
Steve
Referrals: 12 (#3)
Referred by: Alice
```

### Player and Referral Status

| Placeholder | Returns | Notes |
|---|---|---|
| `%xrefer_address%` | `<name>.<domain>` | Player's personal referral address. Blank if the player's name is unknown. |
| `%xrefer_referrer%` | Referrer username | Name of the player's referrer; blank if none, removed, or still loading offline. |
| `%xrefer_referrer_address%` | `<referrer>.<domain>` | Referrer's personal referral address; blank if none. |
| `%xrefer_referrer_ip%` | `<referrer>.<domain>` | Alias for `%xrefer_referrer_address%`. |
| `%xrefer_status%` | `none`, `open`, `done`, or `removed` | Current state of the player's own referral (blank while loading offline). |
| `%xrefer_playtime%` | Whole seconds | Active seconds earned toward this referral (includes live unsaved XaliPlaytime progress), capped at `playtime.requirement`. `0` if none or removed; blank while loading offline. |
| `%xrefer_playtime_formatted%` | Readable duration | `%xrefer_playtime%` written in words from your language file (like `1 hour, 15 minutes`). |
| `%xrefer_required%` | Whole seconds | Configured `playtime.requirement` in seconds (works without a player). |
| `%xrefer_required_formatted%` | Readable duration | Configured `playtime.requirement` written in words (works without a player). |
| `%xrefer_progress%` | `0` to `100` | Percent of `playtime.requirement` completed (`0` if none or removed, `100` when done, blank while loading offline). |

### Counts, Standings, and Server Totals

| Placeholder | Returns | Notes |
|---|---|---|
| `%xrefer_count%` | Whole number (`>= 0`) | All-time total (`referrals + bonus`, never below `0`). |
| `%xrefer_count_referrals%` | Whole number (`>= 0`) | Finished player referrals (not counting admin bonus). |
| `%xrefer_count_bonus%` | Whole number (can be negative) | Admin bonus referrals. |
| `%xrefer_pending%` | Whole number (`>= 0`) | Players invited by this player who have not finished yet. |
| `%xrefer_online_active%` | Whole number (`>= 0`) | Visible online players working on an open referral (hides vanished staff). |
| `%xrefer_position%` | 1-based rank | All-time leaderboard rank; blank if unranked (`total <= 0`). |
| `%xrefer_position_<period>%` | 1-based rank | Rank in `<period>` (like `%xrefer_position_week%` or `%xrefer_position_rolling_month%`); blank if unranked. |
| `%xrefer_count_<period>%` | Whole number (`>= 0`) | Referrals finished during `<period>` (like `%xrefer_count_month%`). Returns `0` if none. Bonuses count only in `all`. |

### Leaderboard Slots

| Placeholder | Returns | Examples |
|---|---|---|
| `%xrefer_top_<n>_name%` | Player name at slot `n` (starting at `1`) | `%xrefer_top_1_name%` |
| `%xrefer_top_<n>_count%` | Total at slot `n` | `%xrefer_top_1_count%` |
| `%xrefer_top_<n>_position%` | Tie-aware rank at slot `n` | `%xrefer_top_2_position%` |
| `%xrefer_top_<period>_<n>_name%` | Player name at slot `n` for `<period>` | `%xrefer_top_week_1_name%` |
| `%xrefer_top_<period>_<n>_count%` | Count at slot `n` for `<period>` | `%xrefer_top_rolling_month_3_count%` |
| `%xrefer_top_<period>_<n>_position%` | Tie-aware rank at slot `n` for `<period>` | `%xrefer_top_day_2_position%` |

`top_*` placeholders return `""` when fewer than `n` players are ranked in that period.

### Valid `<period>` Values

| Calendar | Rolling | All-Time |
|---|---|---|
| `day`, `week`, `month`, `year` | `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` | `all` |

## Internal Message Placeholders

Templates in `plugins/XaliRefer/language/<language>.yml` use named placeholders. Player usernames and untrusted text are escaped automatically so nobody can sneak in colors or fake click actions.

### Format Modifiers

| Syntax | Meaning | Example |
|---|---|---|
| `{name}` | Plain value | `{player}` → `Steve` |
| `{name\|number}` | Number with commas | `{total\|number}` → `1,234` |
| `{name\|plural:one,other}` | Singular or plural word | `{amount\|plural:referral,referrals}` |

### Pagination Placeholders

Paged views (`top`, `list`, `online`, `pending`, `log`) pass these placeholders to `header`, entries, `empty`, and `footer`:

| Placeholder | Value |
|---|---|
| `{previous_page}`, `{current_page}`, `{next_page}`, `{last_page}` | Page numbers (they stay at page 1 or the last page at the ends). |
| `{per_page}`, `{elements}` | Rows per page and total matching rows. |
| `{label}` | Root command label (`xalirefer`). |
| `{command}` | Command without the page number, for clickable buttons like `<click:run_command:'/{command} {next_page}'>&a>></click>`. |

### Section Placeholders

#### General (`commands`, `help`, `referral`, `info`)

| Section | Key(s) | Placeholders |
|---|---|---|
| `commands` | `player-not-found` | `{player}` |
| `commands` | `unknown-period` | `{period}` |
| `commands` | `reload-failed` | `{reason}` |
| `help` | `header`, `lines`, `admin-lines`, `footer` | `{label}` |
| `referral` | `joined`, `joined-locked`, `switched` | `{referrer}`, `{requirement}` |
| `referral` | `unknown-referrer`, `locked`, `completed` | `{referrer}` |
| `referral` | `too-late` | `{window}` |
| `referral` | `completed-referrer` | `{player}`, `{total}` |
| `referral` | `completed-while-away` | `{count}`, `{players}` |
| `info` | `header`, `address`, `count`, `position`, `pending-count`, `progress`, `referral-done`, `referral-removed`, `no-referral`, `footer` | `{player}`, `{address}`, `{total}`, `{referrals}`, `{bonus}`, `{position}`, `{pending}`, `{count}` *(alias for `{pending}`)*, `{referrer}`, `{done}`, `{required}`, `{percent}`, `{label}`, `{command}` |
| `info` | `address-copy` | `{address}`, `{player}`, `{label}`, `{command}` |

#### Lists and Leaderboards (`top`, `list`, `online`, `pending`, `stats`)

| Section | Key(s) | Placeholders |
|---|---|---|
| `top` | `header`, `empty`, `footer` | Pagination placeholders, `{period}`, `{period_key}`, `{label}` |
| `top` | `entry`, `yours` | All `top` placeholders plus `{position}`, `{player}`, `{count}`, `{referrals}`, `{bonus}` |
| `list` | `header`, `empty`, `footer` | Pagination placeholders, `{player}`, `{referrer}`, `{label}` |
| `list` | `entry` | All `list` placeholders plus `{status}` |
| `list` | `progress` | `{done}`, `{required}`, `{percent}` |
| `online` | `header`, `empty`, `footer` | Pagination placeholders, `{referrer}`, `{label}` |
| `online` | `entry-open` | All `online` placeholders plus `{player}`, `{done}`, `{required}`, `{percent}` |
| `online` | `entry-done`, `entry-removed` | All `online` placeholders plus `{player}` |
| `pending` | `header`, `empty`, `footer` | Pagination placeholders, `{label}` |
| `pending` | `entry` | All `pending` placeholders plus `{player}`, `{referrer}`, `{done}`, `{required}`, `{percent}` |
| `stats` | `header`, `players`, `referrals`, `online`, `bonus`, `footer` | `{players}`, `{total}`, `{referrals_total}`, `{completed}`, `{pending}`, `{removed}`, `{active}`, `{online_total}`, `{bonus}`, `{label}`, `{command}` *(on `online`, `{total}` maps to `online_total`; use `{referrals_total}` for all referrals)* |

#### Admin and Logs (`admin`, `log`)

| Section | Key(s) | Placeholders |
|---|---|---|
| `admin` | `given`, `taken` | `{player}`, `{amount}`, `{bonus}`, `{total}` |
| `admin` | `bonus-set` | `{player}`, `{bonus}`, `{total}` *(no `{amount}`)* |
| `admin` | `set-created`, `set-switched`, `set-same` | `{player}`, `{referrer}` |
| `admin` | `redeemed`, `not-referred`, `already-redeemed`, `referral-removed`, `raffle`, `reset-done`, `reset-none` | `{player}` |
| `admin` | `raffle-period` | `{period}`, `{player}` |
| `admin` | `menus-reset` | `{menus}` |
| `admin` | `menus-unknown` | `{menu}`, `{available}` |
| `log` | Shared paged lines (`header`, `empty`, `footer`) | Pagination placeholders, `{player}`, `{address}`, `{label}` |
| `log` | `player-entry` | Shared `log` placeholders plus `{address}`, `{first}`, `{last}` |
| `log` | `account-entry` | Shared `log` placeholders plus `{player}`, `{last}`, `{status}` |
| `log` | `alt-entry` | Shared `log` placeholders plus `{player}`, `{last}`, `{status}`, `{addresses}` |
| `log` | `referral` | `{status}` |
| `log` | `status-open` | `{done}`, `{required}` |
| `log` | `status-done` | `{time}`, `{played}` |
| `log` | `status-removed` | `{by}`, `{time}` |
| `log` | `removed`, `restored`, `already-removed`, `not-removed` | `{player}` |
| `log` | `bad-address` | `{address}` |

## XaliMenu Catalog and Activator Placeholders

When [XaliMenu](https://wiki.xalitoria.com/xali-menu/) is installed, XaliRefer adds fast **catalogs** (dynamic lists that fill menu pages) and an **activator** (an event trigger that runs actions automatically). Color codes inside catalog values are stripped for safety, so put colors in the menu item template instead:

| XaliMenu Extension | Values |
|---|---|
| Catalog `xalirefer:referrals` *(up to 100 rows)* | `{name}`, `{uuid}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}` (`open`/`done`/`removed`), `{online}` (`yes`/`no`, vanish-aware). |
| Catalog `xalirefer:top` (setting `period`, default `all`) | `{position}`, `{name}`, `{uuid}`, `{count}`, `{referrals}`, `{bonus}`. |
| Catalog `xalirefer:online` (setting `include-all`, default `false`) | `{name}`, `{uuid}`, `{referrer}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}` (vanish-aware). |
| Activator `xalirefer:completed` (setting `role = "referrer"\|"referred"\|"any"`) | `role`, `player`, `player_uuid`, `referrer`, `referrer_uuid`, `total`. |

Example XaliMenu leaderboard section showing this month's top referrers:

**File:** `plugins/XaliRefer/menus/top.conf` (excerpt)
```hocon
title = "&8Monthly Top Referrers &7({page}/{pages})"
size = 54
refresh = 30s
pages {
  catalog { type = "xalirefer:top", period = "month" }
  # `x` marks the slots where catalog items appear (pair with a matching `matrix` block in the full menu)
  layout = ["#########", "#xxxxxxx#", "#xxxxxxx#", "#xxxxxxx#", "#xxxxxxx#", "####p####"]
  cell = "x"
  item {
    material = "head:{name}"
    name = "&e#{position} &f{name}"
    lore = [
      "&7Total: &f{count}",
      "&7Completed: &a{referrals} &7| Bonus: &b{bonus}"
    ]
    update = true
  }
}
```
