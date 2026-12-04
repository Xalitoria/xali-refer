package mc.xalitoria.refer.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.xalitoria.util.bukkit.suggestMatching
import com.xalitoria.util.message.Pager
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import com.xalitoria.util.message.send
import com.xalitoria.util.time.Period
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mc.xalitoria.refer.paper.ReferRuntime
import mc.xalitoria.refer.paper.XaliRefer.Companion.debug
import mc.xalitoria.refer.paper.data.constants.Permissions
import mc.xalitoria.refer.paper.data.db.repository.IpRepository
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.model.OnlineEntry
import mc.xalitoria.refer.paper.data.model.Profile
import mc.xalitoria.refer.paper.data.model.Referral
import mc.xalitoria.refer.paper.external.ShippedMenus
import mc.xalitoria.refer.paper.service.BonusOutcome
import mc.xalitoria.refer.paper.service.CompleteOutcome
import mc.xalitoria.refer.paper.service.RaffleOutcome
import mc.xalitoria.refer.paper.service.ResetOutcome
import mc.xalitoria.refer.paper.service.ReviewOutcome
import mc.xalitoria.refer.paper.service.SetOutcome
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max

/**
 * `/xalirefer`, also `/refer`: what a player sees of their referrals, and the admin commands. Everything that reads the
 * database runs off the region thread and answers when it has the result.
 */
class ReferCommand(private val runtime: ReferRuntime) {
    val label = "xalirefer"
    val aliases = listOf("refer", "xrefer", "referral", "xreferral", "ref", "xref", "xalireferral")
    val description = "Referrals: share your address, see how your referrals are doing"

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
    }

    private val msg get() = runtime.messages
    private val service get() = runtime.service

    fun builder(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal(label)
        .requires { it.sender.hasPermission(Permissions.USE) }
        .executes { run(it) { sender -> root(sender) } }
        .then(Commands.literal("help").executes { run(it) { sender -> sender send msg.commands.help(label, sender.hasPermission(Permissions.ADMIN)) } })
        .then(Commands.literal("ip").executes { run(it) { sender -> withSelf(sender) { player -> sender send msg.info.address(address(player.name)) } } })
        .then(Commands.literal("menu")
            .executes { run(it) { sender -> openMenu(sender, top = false) } }
            .then(Commands.literal("top").executes { run(it) { sender -> openMenu(sender, top = true) } })
        )
        .then(Commands.literal("info")
            .executes { run(it) { sender -> self(sender) } }
            .then(playerArgument().executes { run(it) { sender -> info(sender, it.getArgument("player", String::class.java)) } })
        )
        .then(Commands.literal("top")
            .executes { run(it) { sender -> top(sender, Period.ALL, 1) } }
            .then(page().executes { run(it) { sender -> top(sender, Period.ALL, it.getArgument("page", Int::class.java)) } })
            .then(periodArgument()
                .executes { run(it) { sender -> top(sender, periodOf(it), 1) } }
                .then(page().executes { run(it) { sender -> top(sender, periodOf(it), it.getArgument("page", Int::class.java)) } })
            )
        )
        .then(Commands.literal("list")
            .executes { run(it) { sender -> withSelf(sender) { player -> list(sender, profile(player), 1) } } }
            .then(page().executes { run(it) { sender -> withSelf(sender) { player -> list(sender, profile(player), it.getArgument("page", Int::class.java)) } } })
        )
        .then(admin())

    private fun admin(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("admin")
        .requires { it.sender.hasPermission(Permissions.ADMIN) }
        .executes { run(it) { sender -> sender send msg.commands.help(label, true) } }
        .then(online())
        .then(Commands.literal("pending")
            .executes { run(it) { sender -> pending(sender, 1) } }
            .then(page().executes { run(it) { sender -> pending(sender, it.getArgument("page", Int::class.java)) } })
        )
        .then(Commands.literal("stats").executes { run(it) { sender -> stats(sender) } })
        .then(Commands.literal("give")
            .then(playerArgument()
                .executes { run(it) { sender -> bonus(sender, it.getArgument("player", String::class.java), 1) } }
                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes { run(it) { sender -> bonus(sender, it.getArgument("player", String::class.java), it.getArgument("amount", Int::class.java)) } })
            )
        )
        .then(Commands.literal("take")
            .then(playerArgument()
                .executes { run(it) { sender -> bonus(sender, it.getArgument("player", String::class.java), -1) } }
                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes { run(it) { sender -> bonus(sender, it.getArgument("player", String::class.java), -it.getArgument("amount", Int::class.java)) } })
            )
        )
        .then(Commands.literal("setbonus")
            .then(playerArgument()
                .then(Commands.argument("amount", IntegerArgumentType.integer())
                    .executes { run(it) { sender -> setBonus(sender, it.getArgument("player", String::class.java), it.getArgument("amount", Int::class.java)) } })
            )
        )
        .then(Commands.literal("set")
            .then(playerArgument()
                .then(referrerArgument()
                    .executes { run(it) { sender -> setReferrer(sender, it.getArgument("player", String::class.java), it.getArgument("referrer", String::class.java)) } })
            )
        )
        .then(Commands.literal("redeem")
            .then(playerArgument().executes { run(it) { sender -> redeem(sender, it.getArgument("player", String::class.java)) } })
        )
        .then(Commands.literal("reset")
            .then(playerArgument().executes { run(it) { sender -> reset(sender, it.getArgument("player", String::class.java)) } })
        )
        .then(Commands.literal("list")
            .then(playerArgument()
                .executes { run(it) { sender -> adminList(sender, it.getArgument("player", String::class.java), 1) } }
                .then(page().executes { run(it) { sender -> adminList(sender, it.getArgument("player", String::class.java), it.getArgument("page", Int::class.java)) } })
            )
        )
        .then(log())
        .then(Commands.literal("raffle")
            .executes { run(it) { sender -> raffle(sender, Period.ALL) } }
            .then(periodArgument().executes { run(it) { sender -> raffle(sender, periodOf(it)) } })
        )
        .then(menus())
        .then(Commands.literal("reload").executes { run(it) { sender -> reload(sender) } })
        .then(Commands.literal("debug").executes {
            run(it) { sender ->
                val on = runtime.toggleDebug()
                sender send msg.commands.debug.get(on)
            }
        })

    private fun online(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("online")
        .executes { run(it) { sender -> adminOnline(sender, includeAll = false, referrerName = null, page = 1) } }
        .then(page().executes { run(it) { sender -> adminOnline(sender, includeAll = false, referrerName = null, page = it.getArgument("page", Int::class.java)) } })
        .then(Commands.literal("all")
            .executes { run(it) { sender -> adminOnline(sender, includeAll = true, referrerName = null, page = 1) } }
            .then(page().executes { run(it) { sender -> adminOnline(sender, includeAll = true, referrerName = null, page = it.getArgument("page", Int::class.java)) } })
        )
        .then(Commands.literal("by")
            .then(referrerArgument()
                .executes { run(it) { sender -> adminOnline(sender, includeAll = true, referrerName = it.getArgument("referrer", String::class.java), page = 1) } }
                .then(page().executes { run(it) { sender -> adminOnline(sender, includeAll = true, referrerName = it.getArgument("referrer", String::class.java), page = it.getArgument("page", Int::class.java)) } })
            )
        )

    private fun menus(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("menus")
        .then(Commands.literal("reset")
            .executes { run(it) { sender -> resetMenus(sender, null) } }
            .then(Commands.argument("menu", StringArgumentType.word())
                .suggests { _, builder -> builder.suggestMatching(ShippedMenus.NAMES) }
                .executes { run(it) { sender -> resetMenus(sender, it.getArgument("menu", String::class.java)) } }
            )
        )

    private fun log(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("log")
        .requires { it.sender.hasPermission(Permissions.LOG) }
        .executes { run(it) { sender -> sender send msg.commands.help(label, true) } }
        .then(Commands.literal("player")
            .then(playerArgument()
                .executes { run(it) { sender -> logPlayer(sender, it.getArgument("player", String::class.java), 1) } }
                .then(page().executes { run(it) { sender -> logPlayer(sender, it.getArgument("player", String::class.java), it.getArgument("page", Int::class.java)) } })
            )
        )
        .then(Commands.literal("alts")
            .then(playerArgument()
                .executes { run(it) { sender -> logAlts(sender, it.getArgument("player", String::class.java), 1) } }
                .then(page().executes { run(it) { sender -> logAlts(sender, it.getArgument("player", String::class.java), it.getArgument("page", Int::class.java)) } })
            )
        )
        .then(Commands.literal("remove")
            .requires { it.sender.hasPermission(Permissions.REVIEW) }
            .then(playerArgument().executes { run(it) { sender -> review(sender, it.getArgument("player", String::class.java), remove = true) } })
        )
        .then(Commands.literal("restore")
            .requires { it.sender.hasPermission(Permissions.REVIEW) }
            .then(playerArgument().executes { run(it) { sender -> review(sender, it.getArgument("player", String::class.java), remove = false) } })
        )
        .then(Commands.literal("ip")
            .then(Commands.argument("address", StringArgumentType.string())
                .suggests { ctx, builder ->
                    val addresses = visiblePlayers(ctx.source.sender).mapNotNull { service.addressOf(it) }.distinct()
                    builder.suggestMatching(addresses)
                }
                .executes { run(it) { sender -> logAddress(sender, it.getArgument("address", String::class.java), 1) } }
                .then(page().executes { run(it) { sender -> logAddress(sender, it.getArgument("address", String::class.java), it.getArgument("page", Int::class.java)) } })
            )
        )

    // --- Arguments ------------------------------------------------------------------------------------------

    private fun visiblePlayers(viewer: CommandSender): List<Player> =
        runtime.bukkitServer.onlinePlayers.filter { runtime.vanish.canSee(viewer, it) }

    private fun playerArgument(name: String = "player"): RequiredArgumentBuilder<CommandSourceStack, String> =
        Commands.argument(name, StringArgumentType.word()).suggests { ctx, builder ->
            builder.suggestMatching(visiblePlayers(ctx.source.sender).map { it.name })
        }

    private fun referrerArgument(): RequiredArgumentBuilder<CommandSourceStack, String> = playerArgument("referrer")

    private fun periodArgument(): RequiredArgumentBuilder<CommandSourceStack, String> =
        Commands.argument("period", StringArgumentType.word()).suggests { _, builder ->
            builder.suggestMatching(Period.entries.map { it.key })
        }

    private fun page(): RequiredArgumentBuilder<CommandSourceStack, Int> =
        Commands.argument("page", IntegerArgumentType.integer(1))

    /** Runs [block] for the sender of [context], and tells them if it goes wrong; Brigadier is told it went well either way. */
    private fun run(context: CommandContext<CommandSourceStack>, block: (CommandSender) -> Unit): Int {
        val sender = context.source.sender
        try {
            block(sender)
        } catch (e: Exception) {
            runtime.log.fail("Failed to run a command of ${sender.name}", e)
            sender fail msg.commands.unexpectedError
        }
        return Command.SINGLE_SUCCESS
    }

    private fun root(sender: CommandSender) {
        if (sender is Player && runtime.config.data.menu.enabled && runtime.config.data.menu.openOnRoot) {
            if (runtime.menu?.openMain(sender) == true) return
        }
        self(sender)
    }

    private fun openMenu(sender: CommandSender, top: Boolean) = withSelf(sender) { player ->
        val hook = runtime.menu
        val opened = if (hook != null && runtime.config.data.menu.enabled) {
            if (top) hook.openTop(player) else hook.openMain(player)
        } else false
        if (!opened) sender fail msg.commands.menuUnavailable
    }

    private fun self(sender: CommandSender) = withSelf(sender) { player -> info(sender, player.name) }

    private fun withSelf(sender: CommandSender, block: (Player) -> Unit) {
        if (sender is Player) block(sender) else sender fail msg.commands.playerOnly
    }

    private fun profile(player: Player) = service.profileOf(player)

    private fun address(name: String) = "$name.${runtime.config.data.domain}"

    private suspend fun find(sender: CommandSender, name: String): Profile? =
        PlayerRepository.byName(name) ?: run { sender fail msg.commands.playerNotFound(name); null }

    /** Runs [block] off the region thread, propagating [CancellationException] and reporting other errors to [sender]. */
    private fun async(sender: CommandSender, block: suspend () -> Unit) {
        runtime.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runtime.log.fail("Failed to run a command of ${sender.name}", e)
                sender fail msg.commands.unexpectedError
            }
        }
    }

    // --- What a player sees ---------------------------------------------------------------------------------

    private fun info(sender: CommandSender, name: String) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val standing = ReferralRepository.standing(profile.uuid, profile.name)
        service.cacheStanding(profile.uuid, standing)
        val pending = ReferralRepository.pendingCount(profile.uuid)
        val position = service.positionOf(profile.uuid)
        sender send msg.info.header(profile.name)
        sender send msg.info.address(address(profile.name))
        sender send msg.info.count(standing.total, standing.referrals, standing.bonus)
        if (position != null) sender send msg.info.position(position)
        if (pending > 0) sender send msg.info.pendingCount(pending)

        if (sender is Player && sender.uniqueId == profile.uuid) {
            val referral = ReferralRepository.get(profile.uuid)
            if (referral == null || referral.isSelf) sender send msg.info.noReferral
            else if (referral.isRemoved) sender send msg.info.referralRemoved
            else {
                val referrer = PlayerRepository.get(referral.referrer)?.name ?: "?"
                if (referral.isRedeemed) sender send msg.info.referralDone(referrer)
                else {
                    val millis = service.progress(referral)
                    sender send msg.info.progress(referrer, service.words(millis / 1000), service.words(runtime.config.data.playtime.requirement().inWholeSeconds))
                }
            }
        }
    }

    private fun periodOf(context: CommandContext<CommandSourceStack>): Period =
        Period.parse(context.getArgument("period", String::class.java)) ?: Period.ALL

    private fun top(sender: CommandSender, period: Period, page: Int) {
        val board = service.leaderboard(period)
        val pager = Pager(runtime.config.data.leaderboard.perPage, page, *board.toTypedArray())
        val shown = page.coerceIn(1, pager.totalPages)
        sender send msg.info.topHeader(period, shown, pager.totalPages)
        if (board.isEmpty()) sender send msg.info.topEmpty
        pager.getPage(shown).forEach {
            sender send msg.info.topEntry(it.position, it.standing.name, it.standing.total)
        }
    }

    private fun list(sender: CommandSender, profile: Profile, page: Int) = async(sender) {
        sendList(sender, profile, page)
    }

    private suspend fun sendList(sender: CommandSender, profile: Profile, page: Int) {
        val perPage = runtime.config.data.leaderboard.perPage
        val count = ReferralRepository.countByReferrer(profile.uuid)
        val pages = pagesOf(count, perPage)
        val shown = page.coerceIn(1, pages)
        val required = runtime.config.data.playtime.requirement().inWholeSeconds
        sender send msg.info.listHeader(profile.name, shown, pages)
        if (count == 0L) sender send msg.info.listEmpty
        for (entry in ReferralRepository.byReferrer(profile.uuid, (shown - 1L) * perPage, perPage)) {
            val referral = entry.referral
            val status = if (referral.isRemoved) msg.info.listRemoved else if (referral.isRedeemed) msg.info.listDone else {
                val millis = service.progress(referral)
                msg.info.listProgress(service.words(millis / 1000), service.words(required))
            }
            sender send msg.info.listEntry(entry.referredName, status)
        }
    }

    // --- Admin ----------------------------------------------------------------------------------------------

    private fun adminOnline(sender: CommandSender, includeAll: Boolean, referrerName: String?, page: Int) = async(sender) {
        val filterProfile = if (referrerName != null) find(sender, referrerName) ?: return@async else null
        val entries = service.onlineReferrals(sender, includeAll = includeAll, referrerFilter = filterProfile?.uuid)
        val pager = Pager(runtime.config.data.leaderboard.perPage, page, *entries.toTypedArray())
        val shown = page.coerceIn(1, pager.totalPages)
        val header = when {
            filterProfile != null -> msg.admin.onlineByHeader(filterProfile.name, shown, pager.totalPages, entries.size)
            includeAll -> msg.admin.onlineAllHeader(shown, pager.totalPages, entries.size)
            else -> msg.admin.onlineHeader(shown, pager.totalPages, entries.size)
        }
        sender send header
        if (entries.isEmpty()) {
            sender send msg.admin.onlineEmpty
            return@async
        }
        val requiredSec = runtime.config.data.playtime.requirement().inWholeSeconds
        for (entry in pager.getPage(shown)) {
            sender send formatOnlineEntry(entry, requiredSec)
        }
    }

    private fun formatOnlineEntry(entry: OnlineEntry, requiredSec: Long): String = when {
        entry.referral.isRemoved -> msg.admin.onlineEntryRemoved(entry.name, entry.referrerName)
        entry.referral.isRedeemed -> msg.admin.onlineEntryDone(entry.name, entry.referrerName)
        else -> msg.admin.onlineEntryOpen(
            entry.name,
            entry.referrerName,
            service.words(entry.progressMillis / 1000),
            service.words(requiredSec),
            entry.progressPercent,
        )
    }

    private fun pending(sender: CommandSender, page: Int) = async(sender) {
        val perPage = runtime.config.data.leaderboard.perPage
        val total = ReferralRepository.countPending()
        val pages = pagesOf(total, perPage)
        val shown = page.coerceIn(1, pages)
        sender send msg.admin.pendingHeader(shown, pages, total)
        if (total == 0L) {
            sender send msg.admin.pendingEmpty
            return@async
        }
        val requiredMs = service.required.coerceAtLeast(1L)
        val requiredSec = runtime.config.data.playtime.requirement().inWholeSeconds
        for (entry in ReferralRepository.pending((shown - 1L) * perPage, perPage)) {
            val millis = service.progress(entry.referral)
            val percent = ((millis * 100) / requiredMs).toInt().coerceIn(0, 100)
            sender send msg.admin.pendingEntry(
                entry.referredName,
                entry.referrerName,
                service.words(millis / 1000),
                service.words(requiredSec),
                percent,
            )
        }
    }

    private fun stats(sender: CommandSender) = async(sender) {
        val summary = ReferralRepository.stats()
        val allOnline = service.onlineReferrals(sender, includeAll = true)
        val activeOnline = allOnline.count { it.referral.isOpen }
        sender send msg.admin.statsHeader
        sender send msg.admin.statsPlayers(summary.players)
        sender send msg.admin.statsReferrals(summary.totalReferrals, summary.completed, summary.pending, summary.removed)
        sender send msg.admin.statsOnline(activeOnline, allOnline.size)
        sender send msg.admin.statsBonus(summary.totalBonus)
    }

    private fun adminList(sender: CommandSender, name: String, page: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        sendList(sender, profile, page)
    }

    private fun bonus(sender: CommandSender, name: String, amount: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        when (val outcome = service.addBonus(profile.uuid, profile.name, amount, source = "admin")) {
            is BonusOutcome.Updated -> {
                debug("{0} changed the bonus of {1} by {2}", sender.name, profile.name, amount)
                sender pass if (amount > 0) msg.admin.given(profile.name, amount, outcome.standing.bonus) else msg.admin.taken(profile.name, -amount, outcome.standing.bonus)
            }
            is BonusOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
        }
    }

    private fun setBonus(sender: CommandSender, name: String, amount: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        when (val outcome = service.setBonus(profile.uuid, profile.name, amount, source = "admin")) {
            is BonusOutcome.Updated -> {
                debug("{0} set the bonus of {1} to {2}", sender.name, profile.name, amount)
                sender pass msg.admin.bonusSet(profile.name, outcome.standing.bonus, outcome.standing.total)
            }
            is BonusOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
        }
    }

    private fun setReferrer(sender: CommandSender, playerName: String, referrerName: String) = async(sender) {
        val target = find(sender, playerName) ?: return@async
        val referrer = find(sender, referrerName) ?: return@async
        when (val outcome = service.adminSetReferrer(target, referrer, by = sender.name)) {
            SetOutcome.Created -> sender pass msg.admin.setCreated(target.name, referrer.name)
            is SetOutcome.Switched -> sender pass msg.admin.setSwitched(target.name, referrer.name)
            SetOutcome.Same -> sender fail msg.admin.setSame(target.name, referrer.name)
            SetOutcome.Self -> sender fail msg.admin.setSelf
            SetOutcome.AlreadyRedeemed -> sender fail msg.admin.alreadyRedeemed(target.name)
            SetOutcome.Removed -> sender fail msg.admin.referralRemoved(target.name)
            is SetOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
        }
    }

    private fun redeem(sender: CommandSender, name: String) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val referral = ReferralRepository.get(profile.uuid)
        when {
            referral == null || referral.isSelf -> sender fail msg.admin.notReferred(profile.name)
            referral.isRemoved -> sender fail msg.admin.referralRemoved(profile.name)
            referral.isRedeemed -> sender fail msg.admin.alreadyRedeemed(profile.name)
            else -> when (val outcome = service.completeWithOutcome(profile.uuid, source = "admin")) {
                CompleteOutcome.Completed -> sender pass msg.admin.redeemed(profile.name)
                CompleteOutcome.NotApplicable -> sender fail msg.admin.alreadyRedeemed(profile.name)
                is CompleteOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
            }
        }
    }

    private fun reset(sender: CommandSender, name: String) = async(sender) {
        val profile = find(sender, name) ?: return@async
        when (val outcome = service.reset(profile.uuid, profile.name, by = sender.name)) {
            ResetOutcome.Reset -> sender pass msg.admin.resetDone(profile.name)
            ResetOutcome.NotFound -> sender fail msg.admin.resetNone(profile.name)
            is ResetOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
        }
    }

    internal fun resetMenus(sender: CommandSender, menuName: String?) {
        if (!sender.hasPermission(Permissions.ADMIN)) {
            sender fail msg.commands.noPermission
            return
        }
        val hook = runtime.menu
        if (hook == null || !runtime.config.data.menu.enabled) {
            sender fail msg.admin.menusUnavailable
            return
        }
        val normalized = menuName?.trim()?.lowercase()?.let(ShippedMenus::current)
        if (normalized != null && normalized !in ShippedMenus.NAMES) {
            sender fail msg.admin.menusUnknown(menuName.orEmpty(), ShippedMenus.NAMES.joinToString(", "))
            return
        }
        val written = hook.resetMenus(normalized)
        hook.registerMenus()
        if (written.isEmpty()) sender pass msg.admin.menusUpToDate
        else sender pass msg.admin.menusReset(written.joinToString(", "))
    }

    // --- The address log -------------------------------------------------------------------------------------

    private fun pagesOf(count: Long, perPage: Int) = max(1, ((count + perPage - 1) / perPage).toInt())

    private fun logPlayer(sender: CommandSender, name: String, page: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val perPage = runtime.config.data.leaderboard.perPage
        val pages = pagesOf(IpRepository.countByPlayer(profile.uuid), perPage)
        val shown = page.coerceIn(1, pages)
        val sightings = IpRepository.byPlayer(profile.uuid, (shown - 1L) * perPage, perPage)
        sender send msg.log.playerHeader(profile.name, shown, pages)
        sender send msg.log.referral(status(ReferralRepository.get(profile.uuid)))
        if (sightings.isEmpty()) sender send msg.log.empty
        sightings.forEach { sender send msg.log.playerEntry(it.address, time(it.firstSeen), time(it.lastSeen)) }
        if (!runtime.config.data.log.enabled) sender send msg.log.disabled
    }

    private fun logAddress(sender: CommandSender, text: String, page: Int) = async(sender) {
        val address = IpRepository.normalize(text)
        if (address == null) {
            sender fail msg.log.badAddress(text)
            return@async
        }
        val perPage = runtime.config.data.leaderboard.perPage
        val pages = pagesOf(IpRepository.countByAddress(address), perPage)
        val shown = page.coerceIn(1, pages)
        val accounts = IpRepository.byAddress(address, (shown - 1L) * perPage, perPage)
        sender send msg.log.ipHeader(address, shown, pages)
        if (accounts.isEmpty()) sender send msg.log.empty
        accounts.forEach { sender send msg.log.accountEntry(it.name, time(it.lastSeen), status(it.referral)) }
    }

    private fun logAlts(sender: CommandSender, name: String, page: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val alts = IpRepository.alts(profile.uuid)
        val pager = Pager(runtime.config.data.leaderboard.perPage, page, *alts.toTypedArray())
        val shown = page.coerceIn(1, pager.totalPages)
        sender send msg.log.altsHeader(profile.name, shown, pager.totalPages)
        if (alts.isEmpty()) sender send msg.log.empty
        pager.getPage(shown).forEach {
            sender send msg.log.altEntry(it.name, time(it.lastSeen), status(it.referral), it.addresses.joinToString(", "))
        }
    }

    private fun review(sender: CommandSender, name: String, remove: Boolean) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val referral = ReferralRepository.get(profile.uuid)
        when {
            referral == null -> sender fail msg.admin.notReferred(profile.name)
            remove && referral.isRemoved -> sender fail msg.log.alreadyRemoved(profile.name)
            !remove && !referral.isRemoved -> sender fail msg.log.notRemoved(profile.name)
            remove -> when (val outcome = service.removeWithOutcome(profile.uuid, sender.name)) {
                ReviewOutcome.Applied -> sender pass msg.log.removed(profile.name)
                ReviewOutcome.NotApplicable -> sender fail msg.log.alreadyRemoved(profile.name)
                is ReviewOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
            }
            else -> when (val outcome = service.restoreWithOutcome(profile.uuid)) {
                ReviewOutcome.Applied -> sender pass msg.log.restored(profile.name)
                ReviewOutcome.NotApplicable -> sender fail msg.log.notRemoved(profile.name)
                is ReviewOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
            }
        }
    }

    private fun status(referral: Referral?): String = progress(referral) +
        if (referral?.removed != null) msg.log.statusRemoved(referral.removedBy ?: "?", time(referral.removed)) else ""

    private fun progress(referral: Referral?): String = when {
        referral == null -> msg.log.statusNone
        referral.redeemed != null -> msg.log.statusDone(time(referral.redeemed), service.words(referral.playtimeMillis / 1000))
        else -> {
            val millis = service.progress(referral)
            msg.log.statusOpen(service.words(millis / 1000), service.words(runtime.config.data.playtime.requirement().inWholeSeconds))
        }
    }

    private fun time(millis: Long): String = TIME.format(Instant.ofEpochMilli(millis))

    private fun raffle(sender: CommandSender, period: Period) = async(sender) {
        when (val outcome = service.drawRaffle(period)) {
            RaffleOutcome.RefreshFailed -> sender fail msg.commands.unexpectedError
            RaffleOutcome.NoEligible -> sender fail msg.admin.noWinner
            is RaffleOutcome.Winner -> if (period == Period.ALL) {
                sender pass msg.admin.raffle(outcome.profile.name)
            } else {
                sender pass msg.admin.rafflePeriod(msg.info.period(period), outcome.profile.name)
            }
        }
    }

    private fun reload(sender: CommandSender) {
        try {
            runtime.reload()
            sender pass msg.commands.reload
        } catch (e: Exception) {
            runtime.log.fail("Failed to reload the configuration", e)
            sender fail msg.commands.reloadFailed(e.message ?: e.javaClass.simpleName)
        }
    }
}
