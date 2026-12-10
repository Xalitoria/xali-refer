# Public API

`net.xalitoria.refer:api` exposes a Java/Bukkit API and async Bukkit events for Paper and Folia plugins. It uses **only JDK, Bukkit, and `net.xalitoria.refer` types** (no Kotlin stdlib types or `$DefaultImpls` bridges), avoiding `LinkageError` across Java plugins and plugins bundling a different Kotlin version.

## Build setup

Add `net.xalitoria.refer:api` as `compileOnly` (Gradle) or `provided` (Maven) from `https://maven.xali.host/releases`, and declare `XaliRefer` in `paper-plugin.yml` or `plugin.yml`.

### Gradle (Kotlin DSL)

**File:** `build.gradle.kts`
```kotlin
repositories {
    maven("https://maven.xali.host/releases")
}

dependencies {
    compileOnly("net.xalitoria.refer:api:0.7.3")
}
```

### Maven

**File:** `pom.xml`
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

### Plugin dependency

**File:** `paper-plugin.yml`
```yaml
dependencies:
  server:
    XaliRefer:
      load: BEFORE
      required: true # Set false for an optional hook
```

> [!TIP]
> For optional hooks (`required: false`), check `Bukkit.getPluginManager().isPluginEnabled("XaliRefer")` before instantiating your hook class or calling `XaliReferApi.get()`.

---

## `XaliReferApi` reference

Obtain the service registered on Bukkit's `ServicesManager`:

```kotlin
val api = XaliReferApi.get() // throws IllegalStateException if XaliRefer is not enabled
```

```java
XaliReferApi api = XaliReferApi.get();
```

### Methods

| Method | Return type | Threading and behavior |
|---|---|---|
| `getStandingCached(UUID player)` | `ReferralStanding` | Non-blocking; safe on any thread. Falls back to the leaderboard or zeroes while loading asynchronously. |
| `getStanding(UUID player)` | `CompletableFuture<ReferralStanding>` | Queries the database asynchronously and updates the standing cache. |
| `getReferralCached(UUID player)` | `ReferralRecord?` | Non-blocking; returns the cached referral record, or `null` if uncached or not referred. |
| `getReferral(UUID player)` | `CompletableFuture<ReferralRecord?>` | Queries the database asynchronously for the player's referral record (`null` if none). |
| `getPosition(UUID player)` | `Int` | Non-blocking; 1-based all-time rank, or `0` if unranked. |
| `getPosition(UUID player, String period)` | `Int` | Non-blocking; 1-based rank in `period` (`day`, `week`, `month`, `year`, `rolling_*`, `all`; unknown keys default to `all`), or `0` if unranked. |
| `getLeaderboard(String period)` | `List<ReferralStanding>` | Non-blocking; current ranked snapshot for `period` (`all` if unknown). |
| `getOnlineReferrals(Player? viewer, Boolean includeAll)` | `List<OnlineReferral>` | Non-blocking; online players associated with a referral visible to `viewer` (pass `null` to hide vanished staff). `includeAll = false` returns open referrals only. |
| `getReferralAddress(String playerName)` | `String` | Returns `<playerName>.<domain>` using the active `config.yml` domain. |
| `completeReferral(UUID referred)` | `CompletableFuture<Boolean>` | Completes `referred`'s open referral asynchronously (`source = "api"`). Resolves to `true` if completed by this call. |
| `addBonus(UUID player, String playerName, Int amount)` | `CompletableFuture<Int>` | Adjusts `player`'s bonus referrals by `amount` (negative subtracts; `source = "api"`). Resolves to the updated bonus (or current cached bonus if canceled). |

---

## Immutable models (`net.xalitoria.refer`)

### `ReferralStanding`

| Property / Getter | Type | Meaning |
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
| `createdAt` / `getCreatedAt()` | `Instant` | Claim timestamp. |
| `playtimeMillis` / `getPlaytimeMillis()` | `Long` | Credited active playtime in milliseconds. |
| `redeemedAt` / `getRedeemedAt()` | `Instant?` | Completion timestamp (`null` while open). |
| `removedAt` / `getRemovedAt()` | `Instant?` | Soft-removal timestamp (`null` if not removed). |
| `removedBy` / `getRemovedBy()` | `String?` | Staff name or console that removed the referral. |
| `isRedeemed` / `isRedeemed()` | `Boolean` | `redeemedAt != null`. |
| `isRemoved` / `isRemoved()` | `Boolean` | `removedAt != null`. |
| `isOpen` / `isOpen()` | `Boolean` | `!isRedeemed && !isRemoved && referredUuid != referrerUuid`. |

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
| `isRedeemed` / `isRedeemed()` | `Boolean` | Whether completed. |
| `isRemoved` / `isRemoved()` | `Boolean` | Whether soft-removed. |
| `isOpen` / `isOpen()` | `Boolean` | `!isRedeemed && !isRemoved`. |

---

## Async Bukkit events (`net.xalitoria.refer.event`)

> [!IMPORTANT]
> **All XaliRefer events fire asynchronously (`Event(true)`)** from coroutine/database threads. Never touch blocks, entities, inventories, or non-thread-safe Bukkit APIs directly inside a listener—schedule onto the player's entity scheduler (`player.scheduler.run(...)`) or Folia's global region scheduler first.

All 7 events extend `ReferEvent` (`getPlayer()`, `getPlayerUuid()`, `getPlayerName()`) and expose static `getHandlerList()`. Cancellable events extend `CancellableReferEvent` (`getCancelReason()`, `setCancelReason(String?)`; empty suppresses default cancel feedback).

| Event | Cancellable | When fired | Extra getters |
|---|---|---|---|
| `ReferralClaimEvent` | Yes | Before a player claims or switches a referral (join, `/refer admin set`, webhook). | `getReferrerUuid()`, `getReferrerName()`, `getHost()`, `isSwitch()`, `getPreviousReferrerUuid()`, `getPreviousReferrerName()`, `getSource()` |
| `ReferralCompleteEvent` | Yes | Before an open referral completes (`playtime`, `admin`, `restore`, `api`, `webhook`). | `getReferredPlayer()`, `getReferrerPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getPlaytimeMillis()`, `getSource()` |
| `ReferralCompletedEvent` | **No** | After completion is saved and standing is updated. | Same as `ReferralCompleteEvent` plus `getReferrerTotal()` |
| `ReferralRemoveEvent` | Yes | Before soft-removal (`/refer admin log remove`, webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getRemovedBy()` |
| `ReferralRestoreEvent` | Yes | Before restoring a removed referral (`/refer admin log restore`, webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()` |
| `ReferralResetEvent` | Yes | Before permanently deleting a referral row (`/refer admin reset`, webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getResetBy()` |
| `ReferralBonusChangeEvent` | Yes | Before a player's bonus changes (`/refer admin give\|take\|setbonus`, API, webhook). | `getOldBonus()`, `getNewBonus()`, `getDelta()`, `getSource()` |

> [!NOTE]
> On `ReferralCompleteEvent` and `ReferralCompletedEvent`, `getPlayer()` returns `referredPlayer` if online, otherwise `referrerPlayer` (or `null` if neither is online on that server).

---

## Code examples

### Kotlin (Folia-safe)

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

        // Non-blocking in-memory lookups (safe on any thread)
        val standing = api.getStandingCached(uuid)
        val monthlyRank = api.getPosition(uuid, "month")
        plugin.logger.info("${standing.playerName}: ${standing.total} total (month #$monthlyRank)")

        // Async database write
        api.addBonus(uuid, standing.playerName, 1).thenAccept { newBonus ->
            plugin.logger.info("New bonus: $newBonus")
        }
    }

    @EventHandler
    fun onClaim(event: ReferralClaimEvent) {
        if (event.host.startsWith("blocked.")) {
            event.isCancelled = true
            event.setCancelReason("That referral address is not eligible.")
        }
    }

    @EventHandler
    fun onCompleted(event: ReferralCompletedEvent) {
        if (event.referrerTotal == 5) {
            val referrer = event.referrerPlayer ?: return
            // Folia-safe: run player mutations on the entity scheduler
            referrer.scheduler.run(plugin, { _ ->
                referrer.giveExpLevels(10)
            }, null)
        }
    }
}
```

### Java (Folia-safe)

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

Because every event exposes `getPlayer()` and static `getHandlerList()`, **ConditionalEvents** hooks into XaliRefer with `type: custom`:

**File:** `plugins/ConditionalEvents/config.yml`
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
