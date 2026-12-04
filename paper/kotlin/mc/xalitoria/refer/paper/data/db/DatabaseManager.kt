package mc.xalitoria.refer.paper.data.db

import com.xalitoria.util.database.Databases
import com.xalitoria.util.database.inTransaction
import com.xalitoria.util.config.DatabaseConfig
import com.zaxxer.hikari.HikariDataSource
import mc.xalitoria.refer.paper.XaliRefer
import mc.xalitoria.refer.paper.XaliRefer.Companion.debug
import mc.xalitoria.refer.paper.data.db.tables.BonusTable
import mc.xalitoria.refer.paper.data.db.tables.IpTable
import mc.xalitoria.refer.paper.data.db.tables.PlayerTable
import mc.xalitoria.refer.paper.data.db.tables.ReferralTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction

/** HikariCP pool and Exposed [Database] for the plugin's tables (see [mc.xalitoria.refer.paper.data.db.tables]). */
object DatabaseManager {
    lateinit var dataSource: HikariDataSource
        private set
    lateinit var database: Database
        private set

    var tablePrefix = "xalirefer_"
        private set

    fun tableName(name: String): String = tablePrefix + name

    fun connect(plugin: XaliRefer, config: DatabaseConfig) {
        attach(Databases.openPool("XaliRefer-DB", plugin.dataFolder, config), config)
    }

    /** Sets up the schema on [source]. The prefix is set first, as table objects read it once. */
    internal fun attach(source: HikariDataSource, config: DatabaseConfig) {
        dataSource = source
        tablePrefix = DatabaseConfig.checkPrefix(config.tablePrefix)
        database = Databases.connect(source, Databases.Retry(attempts = 8, minDelayMillis = 5, maxDelayMillis = 60))
        debug("Attaching database: prefix='{0}'", tablePrefix)

        Databases.migrate(database, PlayerTable, ReferralTable, BonusTable, IpTable) { debug("Schema statement: {0}", it) }
    }

    fun close() {
        if (::dataSource.isInitialized) dataSource.close()
    }

    /** Runs [statement] in a suspending transaction on [Dispatchers.IO]; nested calls join the outer one. */
    suspend fun <T> dbTransaction(statement: suspend JdbcTransaction.() -> T): T =
        database.inTransaction(statement)
}
