package io.github.ngth1010v.campusradar.data.backup

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import io.github.ngth1010v.campusradar.data.db.CampusRadarDatabase
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.util.LocalePrefs
import io.github.ngth1010v.campusradar.util.ThemePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class RestoreError { NOT_OURS, NEWER_APP, CORRUPTED }

class RestoreException(val error: RestoreError) : Exception()

/**
 * All app data is one SQLite file (sources, events, history, settings incl. language and theme).
 * Export writes a consistent snapshot of it (`VACUUM INTO`, no -wal/-shm); restore swaps it in and
 * restarts the process (Outgo pattern). API keys are not in it: they live in the Android Keystore,
 * bound to this phone, and stay as they are.
 */
class BackupManager(private val context: Context, private val database: () -> CampusRadarDatabase) {
    private val dbFile: File get() = context.getDatabasePath(CampusRadarDatabase.NAME)

    suspend fun export(destination: Uri): Result<Long> = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "export-${System.currentTimeMillis()}.sqlite")
        try {
            val db = database().openHelper.writableDatabase
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            db.execSQL("VACUUM INTO '${tmp.path.replace("'", "''")}'")
            check(isIntegrityOk(tmp)) { "integrity check failed" }
            val out = context.contentResolver.openOutputStream(destination) ?: error("could not open destination")
            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            Result.success(tmp.length())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            tmp.delete()
        }
    }

    /** Copies [source] to a temp file and checks it is a readable Campus Radar database this app can open. */
    suspend fun validate(source: Uri): Result<File> = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "restore-${System.currentTimeMillis()}.sqlite")
        fun fail(e: RestoreError): Result<File> { tmp.delete(); return Result.failure(RestoreException(e)) }
        try {
            val input = context.contentResolver.openInputStream(source) ?: return@withContext fail(RestoreError.CORRUPTED)
            input.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            val (appId, version) = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                pragma(db, "application_id") to pragma(db, "user_version")
            }
            when {
                appId != CampusRadarDatabase.APPLICATION_ID -> fail(RestoreError.NOT_OURS)
                version > CampusRadarDatabase.SCHEMA_VERSION -> fail(RestoreError.NEWER_APP)
                !isIntegrityOk(tmp) -> fail(RestoreError.CORRUPTED)
                else -> Result.success(tmp)
            }
        } catch (t: Throwable) {
            fail(RestoreError.NOT_OURS)
        }
    }

    /** Call only after [validate] succeeded. Replaces the live database and restarts the app; never returns. */
    suspend fun applyAndRestart(validated: File) = withContext(Dispatchers.IO) {
        val db = database()
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        db.close()
        // One safety copy of the data being replaced, in case the restore was a mistake.
        if (dbFile.exists()) dbFile.copyTo(File(context.filesDir, "before-restore.sqlite"), overwrite = true)
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
        validated.copyTo(dbFile, overwrite = true)
        validated.delete()
        mirrorPrefs()
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    /** Language and theme are read before the database opens: copy the restored values to their prefs mirrors. */
    private fun mirrorPrefs() {
        val settings = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT key, value FROM setting WHERE key IN (?, ?, ?)", arrayOf(Keys.LOCALE, Keys.THEME_COLOR, Keys.THEME_MODE)).use { c ->
                buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
            }
        }
        LocalePrefs.set(context, settings[Keys.LOCALE].orEmpty())
        ThemePrefs.save(context, settings[Keys.THEME_COLOR]?.toIntOrNull())
        ThemePrefs.saveMode(context, settings[Keys.THEME_MODE].orEmpty())
    }

    private fun pragma(db: SQLiteDatabase, name: String): Int =
        db.rawQuery("PRAGMA $name", null).use { c -> c.moveToFirst(); c.getInt(0) }

    private fun isIntegrityOk(file: File): Boolean = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA integrity_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
        }
    }.getOrDefault(false)
}
