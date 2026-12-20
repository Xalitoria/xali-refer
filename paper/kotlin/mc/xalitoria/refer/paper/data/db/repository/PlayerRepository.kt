package mc.xalitoria.refer.paper.data.db.repository

import mc.xalitoria.refer.paper.data.db.DatabaseManager.dbTransaction
import mc.xalitoria.refer.paper.data.db.tables.PlayerTable
import mc.xalitoria.refer.paper.data.model.Profile
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

/** Database queries and upserts for the `player` lookup table. */
object PlayerRepository {
    private fun ResultRow.toProfile() = Profile(this[PlayerTable.uuid].toJavaUuid(), this[PlayerTable.name])

    /** Makes the row of the player [uuid], or brings their name and time up to date. Blank [name] preserves an existing stored name. Joins the transaction it is called in. */
    internal fun JdbcTransaction.upsertPlayer(uuid: UUID, name: String, now: Long = System.currentTimeMillis()) {
        val id = uuid.toKotlinUuid()
        val refresh = {
            PlayerTable.update({ PlayerTable.uuid eq id }) {
                if (name.isNotBlank()) {
                    it[PlayerTable.name] = name
                    it[nameLower] = name.lowercase()
                }
                it[lastSeen] = now
            }
        }
        if (refresh() == 0) {
            val inserted = PlayerTable.insertIgnore {
                it[PlayerTable.uuid] = id
                it[PlayerTable.name] = name
                it[nameLower] = name.lowercase()
                it[firstSeen] = now
                it[lastSeen] = now
            }
            // Another server or coroutine inserted it between the two statements.
            if (inserted.insertedCount == 0) refresh().run {}
        }
    }

    /** The player arrives or is seen again: their row is made, or kept up to date with their name and the time. */
    suspend fun seen(uuid: UUID, name: String, now: Long = System.currentTimeMillis()) {
        dbTransaction { upsertPlayer(uuid, name, now) }
    }

    /** Earliest recorded network timestamp for [uuid] (`first_seen`, or `last_seen` for pre-migration rows), or null if unseen. */
    suspend fun firstSeen(uuid: UUID): Long? = dbTransaction {
        val row = PlayerTable.selectAll().where { PlayerTable.uuid eq uuid.toKotlinUuid() }.singleOrNull() ?: return@dbTransaction null
        val first = row[PlayerTable.firstSeen]
        if (first > 0L) first else row[PlayerTable.lastSeen]
    }

    suspend fun get(uuid: UUID): Profile? = dbTransaction {
        PlayerTable.selectAll().where { PlayerTable.uuid eq uuid.toKotlinUuid() }.singleOrNull()?.toProfile()
    }

    /** A player by name in any case. The one seen last, if a name has changed hands. */
    suspend fun byName(name: String): Profile? = dbTransaction {
        PlayerTable.selectAll()
            .where { PlayerTable.nameLower eq name.lowercase() }
            .orderBy(PlayerTable.lastSeen, SortOrder.DESC)
            .limit(1)
            .firstOrNull()?.toProfile()
    }

    suspend fun getAll(uuids: Collection<UUID>): Map<UUID, Profile> {
        if (uuids.isEmpty()) return emptyMap()
        return dbTransaction {
            PlayerTable.selectAll()
                .where { PlayerTable.uuid inList uuids.map { it.toKotlinUuid() } }
                .map { it.toProfile() }
                .associateBy { it.uuid }
        }
    }
}
