package com.omnilog.app.data.db

import android.content.res.AssetManager
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import java.util.zip.CRC32

class MigrationException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

data class SqlMigration(val version: Int, val description: String, val script: String, val sql: String) {
    /** Line endings are normalised so a checkout on another OS does not change the checksum. */
    val checksum: Long = CRC32().apply { update(sql.replace("\r\n", "\n").toByteArray()) }.value

    companion object {
        private val NAME = Regex("""V(\d+)__(.+)\.sql""")

        fun parse(fileName: String, sql: String): SqlMigration {
            val match = NAME.matchEntire(fileName) ?: throw MigrationException("Bad migration file name: $fileName")
            val (version, description) = match.destructured
            return SqlMigration(version.toInt(), description.replace('_', ' '), fileName, sql)
        }

        fun fromAssets(assets: AssetManager, dir: String = "db/migration"): List<SqlMigration> =
            assets.list(dir).orEmpty().filter { it.endsWith(".sql") }
                .map { name -> parse(name, assets.open("$dir/$name").bufferedReader().use { it.readText() }) }
    }
}

/**
 * Applies versioned SQL files (V1__init.sql, V2__...sql) the way Flyway does, because Flyway itself does not
 * run on Android: every script runs once, in order, in a transaction, and is recorded with a checksum in
 * `schema_history`. Changing a script that was already applied is an error.
 *
 * `PRAGMA user_version` is kept in step, so Room opens the file as up to date and validates it against the entities.
 */
class SqlMigrator(migrations: List<SqlMigration>) {

    private val migrations = migrations.sortedBy { it.version }
    val latestVersion: Int = this.migrations.lastOrNull()?.version ?: 0

    init {
        this.migrations.forEachIndexed { i, m ->
            if (m.version != i + 1) throw MigrationException("Expected migration V${i + 1} but found ${m.script}")
        }
    }

    fun migrate(db: SQLiteConnection) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS schema_history (
                version INTEGER NOT NULL PRIMARY KEY, description TEXT NOT NULL, script TEXT NOT NULL,
                checksum INTEGER NOT NULL, installed_on INTEGER NOT NULL, execution_ms INTEGER NOT NULL)""",
        )
        val applied = appliedChecksums(db)
        applied.keys.maxOrNull()?.let {
            if (it > latestVersion) throw MigrationException("Database is at V$it, newer than this app (V$latestVersion)")
        }
        for (migration in migrations) {
            when (applied[migration.version]) {
                null -> apply(db, migration)
                migration.checksum -> Unit
                else -> throw MigrationException("${migration.script} was changed after it had been applied")
            }
        }
    }

    private fun appliedChecksums(db: SQLiteConnection): Map<Int, Long> =
        db.prepare("SELECT version, checksum FROM schema_history").use { st ->
            buildMap { while (st.step()) put(st.getLong(0).toInt(), st.getLong(1)) }
        }

    private fun apply(db: SQLiteConnection, migration: SqlMigration) {
        val start = System.currentTimeMillis()
        db.execSQL("BEGIN IMMEDIATE")
        try {
            splitSql(migration.sql).forEach(db::execSQL)
            db.prepare("INSERT INTO schema_history VALUES (?, ?, ?, ?, ?, ?)").use { st ->
                st.bindLong(1, migration.version.toLong())
                st.bindText(2, migration.description)
                st.bindText(3, migration.script)
                st.bindLong(4, migration.checksum)
                st.bindLong(5, start)
                st.bindLong(6, System.currentTimeMillis() - start)
                st.step()
            }
            // Room stores a hash of the schema it last saw. Dropping it makes Room validate the new schema.
            db.execSQL("DROP TABLE IF EXISTS room_master_table")
            db.execSQL("PRAGMA user_version = ${migration.version}")
            db.execSQL("COMMIT")
        } catch (e: Exception) {
            runCatching { db.execSQL("ROLLBACK") }
            throw MigrationException("${migration.script} failed: ${e.message}", e)
        }
    }
}

/** Opens connections with [delegate] and migrates the database before anyone else gets to see it. */
class MigratingDriver(private val delegate: SQLiteDriver, private val migrator: SqlMigrator) : SQLiteDriver by delegate {
    private val lock = Any()
    private var migrated = false

    override fun open(fileName: String): SQLiteConnection {
        val connection = delegate.open(fileName)
        synchronized(lock) {
            if (!migrated) {
                try {
                    migrator.migrate(connection)
                } catch (e: Exception) {
                    connection.close()
                    throw e
                }
                migrated = true
            }
        }
        return connection
    }
}
