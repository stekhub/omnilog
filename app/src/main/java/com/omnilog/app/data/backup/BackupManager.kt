package com.omnilog.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.omnilog.app.MainActivity
import com.omnilog.app.data.db.OmnilogDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.system.exitProcess

class InvalidBackupException(cause: Throwable? = null) : IOException("Not a usable Omnilog backup", cause)

/** Exports and imports the whole database as one SQLite file. API keys are not part of it. */
@Singleton
class BackupManager @Inject constructor(@ApplicationContext private val context: Context) {

    suspend fun export(target: Uri) = withContext(Dispatchers.IO) {
        val copy = File(context.cacheDir, "export.db").apply { delete() }
        try {
            // VACUUM INTO writes a consistent copy, including changes that are still in the write-ahead log.
            BundledSQLiteDriver().open(context.getDatabasePath(OmnilogDatabase.FILE_NAME).path).use { db ->
                db.prepare("VACUUM INTO ?").use { st ->
                    st.bindText(1, copy.path)
                    st.step()
                }
            }
            val out = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Cannot write to $target")
            out.use { stream -> copy.inputStream().use { it.copyTo(stream) } }
        } finally {
            copy.delete()
        }
        Unit
    }

    /** Checks the file and stages it. It replaces the database on the next start, see [applyPendingRestore]. */
    suspend fun stageRestore(source: Uri) = withContext(Dispatchers.IO) {
        val staged = File(context.noBackupFilesDir, STAGED_TMP)
        try {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("Cannot read $source")
            input.use { stream -> staged.outputStream().use { stream.copyTo(it) } }
            verify(staged)
            if (!staged.renameTo(stagedFile(context))) throw IOException("Cannot stage the backup")
        } finally {
            staged.delete()
        }
    }

    private fun verify(file: File) {
        val version = try {
            BundledSQLiteDriver().open(file.path, SQLITE_OPEN_READONLY).use { db ->
                val healthy = db.prepare("PRAGMA integrity_check").use { it.step() && it.getText(0) == "ok" }
                if (!healthy) throw InvalidBackupException()
                db.prepare("SELECT MAX(version) FROM schema_history").use { if (it.step()) it.getLong(0) else 0 }
            }
        } catch (e: InvalidBackupException) {
            throw e
        } catch (e: Exception) {
            throw InvalidBackupException(e)
        }
        if (version !in 1..OmnilogDatabase.VERSION) throw InvalidBackupException()
    }

    fun restartApp() {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        exitProcess(0)
    }

    companion object {
        private const val STAGED_TMP = "restore.tmp"
        private fun stagedFile(context: Context) = File(context.noBackupFilesDir, "restore.db")

        /** Must run before the database is opened. The replaced database is kept next to it as a safety copy. */
        fun applyPendingRestore(context: Context) {
            val staged = stagedFile(context).takeIf { it.exists() } ?: return
            val db = context.getDatabasePath(OmnilogDatabase.FILE_NAME)
            db.parentFile?.mkdirs()
            for (suffix in listOf("", "-wal", "-shm")) {
                val old = File(db.path + suffix)
                val kept = File(db.parentFile, "before-restore.db$suffix")
                kept.delete()
                if (old.exists() && !old.renameTo(kept)) throw IOException("Cannot move ${old.name} aside")
            }
            if (!staged.renameTo(db)) throw IOException("Cannot restore the backup")
        }
    }
}
