# Public API

`refer/api` (`net.xalitoria.refer:api`) provides a clean Java/Bukkit API and asynchronous Bukkit events for Paper and Folia plugins. It exposes **only JDK, Bukkit, and `net.xalitoria.refer` types** (no Kotlin stdlib types or `$DefaultImpls` bridge methods), so Java plugins and Kotlin plugins bundling a different Kotlin version can compile against it safely without `LinkageError`.

## Build setup

XaliRefer's API is published to `https://maven.xali.host/releases`. Always declare it as `compileOnly` (Gradle) or `provided` (Maven)—XaliRefer bundles the API at runtime—and list `XaliRefer` as a dependency in your `paper-plugin.yml` or `plugin.yml`.

### Gradle (Kotlin DSL)

```kotlin
repositories {
    maven("https://maven.xali.host/releases")
}

dependencies {
    compileOnly("net.xalitoria.refer:api:0.7.3")
}
```

### Maven

```xml
<repositories>
    <repository>
        <id>xali-releases</id>
        <url>https://maven.xali.host/releases</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>net.xalitoria.refer</groupId>
        <artifactId>api</artifactId>
        <version>0.7.3</version>
        <scope>provided</scope>
    </dependency>
</dependencies>
```

### Plugin dependency declaration (`paper-plugin.yml`)

```yaml
dependencies:
  server:
    XaliRefer:
      load: BEFORE
      required: true # set false for an optional hook
```

---

## `XaliReferApi` reference

Obtain the singleton service registered on Bukkit's `ServicesManager`:

```kotlin
val api = XaliReferApi.get() // throws IllegalStateException if XaliRefer is not enabled
```

```java
XaliReferApi api = XaliReferApi.get();
```

### Methods

| Method | Return type | Threading / Behavior |
|---|---|---|
| `getStandingCached(UUID player)` | `ReferralStanding` | Non-blocking; safe on any thread. Falls back to the leaderboard or zeroes while loading asynchronously. |
| `getStanding(UUID player)` | `CompletableFuture<ReferralStanding>` | Queries the database asynchronously and updates the standing cache. |
| `getReferralCached(UUID player)` | `ReferralRecord?` | Non-blocking; returns the player's cached referral record, or `null` if uncached or not referred. |
| `getReferral(UUID player)` | `CompletableFuture<ReferralRecord?>` | Queries the database asynchronously for the player's referral record (`null` if not referred). |
| `getPosition(UUID player)` | `Int` | Non-blocking; 1-based rank on the all-time leaderboard, or `0` when unranked. |
| `getPosition(UUID player, String period)` | `Int` | Non-blocking; 1-based rank in `period` (`day`, `week`, `month`, `year`, `rolling_*`, `all`; unknown keys default to `all`), or `0` when unranked. |
| `getLeaderboard(String period)` | `List<ReferralStanding>` | Non-blocking; current ranked snapshot for `period` (`all` if unknown). |
| `getOnlineReferrals(Player? viewer, Boolean includeAll)` | `List<OnlineReferral>` | Non-blocking; online players associated with a referral visible to `viewer` (pass `null` to hide vanished staff). When `includeAll` is `false`, returns only open/in-progress referrals. |
| `getReferralAddress(String playerName)` | `String` | Returns `<playerName>.<domain>` using the active `config.yml` domain. |
| `completeReferral(UUID referred)` | `CompletableFuture<Boolean>` | Completes `referred`'s open referral asynchronously (`source = "api"`). Resolves to `true` if completed by this call (not already done/removed/canceled). |
| `addBonus(UUID player, String playerName, Int amount)` | `CompletableFuture<Int>` | Adjusts `player`'s bonus referrals by `amount` (negative to subtract, `source = "api"`). Resolves to the player's updated bonus (or current cached bonus if canceled). |

---

## Immutable models (`net.xalitoria.refer`)

### `ReferralStanding`

| Property (Kotlin) / Getter (Java) | Type | Meaning |
|---|---|---|
| `playerUuid` / `getPlayerUuid()` | `UUID` | Player UUID. |
| `playerName` / `getPlayerName()` | `String` | Latest known username. |
| `referrals` / `getReferrals()` | `Int` | Completed referrals from players. |
| `bonus` / `getBonus()` | `Int` | Signed admin bonus adjustment. |
| `total` / `getTotal()` | `Int` | Ranked total (`referrals + bonus`, clamped to `>= 0`). |

### `ReferralRecord`

| Property / Getter | Type | Meaning |
|---|---|---|
| `referredUuid` / `getReferredUuid()` | `UUID` | Referred player's UUID. |
| `referredName` / `getReferredName()` | `String` | Referred player's name. |
| `referrerUuid` / `getReferrerUuid()` | `UUID` | Referrer's UUID. |
| `referrerName` / `getReferrerName()` | `String` | Referrer's name. |
| `createdAt` / `getCreatedAt()` | `Instant` | When the referral was claimed. |
| `playtimeMillis` / `getPlaytimeMillis()` | `Long` | Credited active playtime in milliseconds. |
| `redeemedAt` / `getRedeemedAt()` | `Instant?` | Completion timestamp (`null` while open). |
| `removedAt` / `getRemovedAt()` | `Instant?` | Soft-removal timestamp (`null` if not removed). |
| `removedBy` / `getRemovedBy()` | `String?` | Staff name or console that removed the referral. |
| `isRedeemed` / `isRedeemed()` | `Boolean` | `redeemedAt != null`. |
| `isRemoved` / `isRemoved()` | `Boolean` | `removedAt != null`. |
| `isOpen` / `isOpen()` | `Boolean` | Open and actively progressing (`!isRedeemed && !isRemoved && referredUuid != referrerUuid`). |

### `OnlineReferral`

| Property / Getter | Type | Meaning |
|---|---|---|
| `playerUuid` / `getPlayerUuid()` | `UUID` | Online referred player's UUID. |
| `playerName` / `getPlayerName()` | `String` | Online referred player's name. |
| `referrerUuid` / `getReferrerUuid()` | `UUID` | Referrer's UUID. |
| `referrerName` / `getReferrerName()` | `String` | Referrer's name. |
| `playtimeMillis` / `getPlaytimeMillis()` | `Long` | Live active playtime (saved + pending unsaved XaliPlaytime). |
| `requiredMillis` / `getRequiredMillis()` | `Long` | Configured completion requirement in milliseconds. |
| `progressPercent` / `getProgressPercent()` | `Int` | Progress percentage (`0..100`). |
| `isRedeemed` / `isRedeemed()` | `Boolean` | Whether the referral is completed. |
| `isRemoved` / `isRemoved()` | `Boolean` | Whether the referral was soft-removed. |
| `isOpen` / `isOpen()` | `Boolean` | `!isRedeemed && !isRemoved`. |

---

## Async Bukkit events (`net.xalitoria.refer.event`)

> [!IMPORTANT]
> **All XaliRefer events fire asynchronously (`Event(true)`)** from coroutine/database threads so gameplay threads are never blocked. On **Paper and Folia**, never touch blocks, inventories, entities, or Bukkit APIs that require a region thread directly inside an event handler—schedule onto the player's entity scheduler (`player.scheduler.run(...)`) or Folia's global region scheduler first.

All 7 concrete events extend `ReferEvent` (`getPlayer()`, `getPlayerUuid()`, `getPlayerName()`) and expose static `getHandlerList()`. Cancellable events extend `CancellableReferEvent`, which adds `getCancelReason()` and `setCancelReason(String?)` (leave empty to suppress default cancel feedback).

| Event | Cancellable | When fired | Extra getters |
|---|---|---|---|
| `ReferralClaimEvent` | Yes | Before a player claims or switches a referral (on join, `/refer admin set`, or webhook). | `getReferrerUuid()`, `getReferrerName()`, `getHost()`, `isSwitch()`, `getPreviousReferrerUuid()`, `getPreviousReferrerName()`, `getSource()` |
| `ReferralCompleteEvent` | Yes | Before an open referral completes (via `playtime`, `admin`, `restore`, `api`, or `webhook`). | `getReferredPlayer()`, `getReferrerPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getPlaytimeMillis()`, `getSource()` |
| `ReferralCompletedEvent` | **No** | After a referral has completed in the database and the referrer's standing is updated. | Same as `ReferralCompleteEvent` plus `getReferrerTotal()` |
| `ReferralRemoveEvent` | Yes | Before a referral is soft-removed (`/refer admin log remove` or webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getRemovedBy()` |
| `ReferralRestoreEvent` | Yes | Before a removed referral is restored (`/refer admin log restore` or webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()` |
| `ReferralResetEvent` | Yes | Before a player's referral row is permanently deleted (`/refer admin reset` or webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getResetBy()` |
| `ReferralBonusChangeEvent` | Yes | Before a player's bonus count changes (`/refer admin give\|take\|setbonus`, API, or webhook). | `getOldBonus()`, `getNewBonus()`, `getDelta()`, `getSource()` |

> [!NOTE]
> On `ReferralCompleteEvent` and `ReferralCompletedEvent`, `getPlayer()` returns `referredPlayer` if online, otherwise `referrerPlayer` (or `null` if neither is online on this server).

---

## Code examples

### Kotlin example (Folia-safe)

```kotlin
import net.xalitoria.refer.XaliReferApi
import net.xalitoria.refer.event.ReferralClaimEvent
import net.xalitoria.refer.event.ReferralCompletedEvent
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import java.util.UUID

class ReferIntegration(private val plugin: Plugin) : Listener {

    fun checkStanding(uuid: UUID) {
        val api = XaliReferApi.get()

        // Fast in-memory lookups (safe on any thread)
        val standing = api.getStandingCached(uuid)
        val monthlyRank = api.getPosition(uuid, "month")
        plugin.logger.info("${standing.playerName} has ${standing.total} total referrals (month rank #$monthlyRank)")

        // Async database write
        api.addBonus(uuid, standing.playerName, 1).thenAccept { newBonus ->
            plugin.logger.info("New bonus: $newBonus")
        }
    }

    @EventHandler
    fun onClaim(event: ReferralClaimEvent) {
        // Runs asynchronously: do not call non-thread-safe Bukkit APIs directly.
        if (event.host.startsWith("blocked.")) {
            event.isCancelled = true
            event.setCancelReason("That referral address is not eligible.")
        }
    }

    @EventHandler
    fun onCompleted(event: ReferralCompletedEvent) {
        // Milestone reward at 5 total referrals
        if (event.referrerTotal == 5) {
            val referrer = event.referrerPlayer ?: return
            // Folia-safe: hop onto the player's entity scheduler before touching player state
            referrer.scheduler.run(plugin, { _ ->
                referrer.giveExpLevels(10)
            }, null)
        }
    }
}
```

### Java example (Folia-safe)

```java
import net.xalitoria.refer.ReferralStanding;
import net.xalitoria.refer.XaliReferApi;
import net.xalitoria.refer.event.ReferralCompletedEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

public final class ReferHook implements Listener {
    private final Plugin plugin;

    public ReferHook(Plugin plugin) {
        this.plugin = plugin;
    }

    public void inspectAndComplete(UUID referredUuid) {
        XaliReferApi api = XaliReferApi.get();
        ReferralStanding standing = api.getStandingCached(referredUuid);
        int rank = api.getPosition(referredUuid, "week");

        plugin.getLogger().info(standing.getPlayerName() + " total=" + standing.getTotal() + " weekRank=" + rank);

        api.completeReferral(referredUuid).thenAccept(completed -> {
            if (completed) {
                plugin.getLogger().info("Completed referral for " + referredUuid);
            }
        });
    }

    @EventHandler
    public void onReferralCompleted(ReferralCompletedEvent event) {
        if (event.getReferrerTotal() == 10) {
            Player referrer = event.getReferrerPlayer();
            if (referrer != null) {
                referrer.getScheduler().run(plugin, task -> {
                    referrer.sendRichMessage("<gold>You reached 10 referrals!</gold>");
                }, null);
            }
        }
    }
}
```

---

## ConditionalEvents integration

Because every concrete event exposes `getPlayer()` and static `getHandlerList()`, **ConditionalEvents** can hook directly into XaliRefer using `type: custom`:

```yaml
Events:
  referral_milestone_5:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralCompletedEvent
      player_variable: getReferrerPlayer()
      variables_to_capture:
        - "%referred%;getReferredName()"
        - "%referrer%;getReferrerName()"
        - "%total%;getReferrerTotal()"
    conditions:
      - "%total% == 5"
    actions:
      default:
        - "console_command: broadcast &d%referrer% &fjust reached &d5 referrals &fthanks to &d%referred%&f!"

  block_claim_with_permission:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralClaimEvent
      player_variable: getPlayer()
      variables_to_capture:
        - "%referrer%;getReferrerName()"
    conditions:
      - "%player_has_permission_server.norefer% == yes"
    actions:
      default:
        - "cancel_event: true"
        - "message: &cYou are not eligible to claim a referral."
```
