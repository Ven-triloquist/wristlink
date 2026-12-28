package dev.wristlink.health

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import dev.wristlink.MainActivity
import dev.wristlink.PhoneNotify
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.WatchLink
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * All health data in one file you keep yourself, for a new or reset phone (Android's own backup is off, so nothing
 * leaves the phone unasked). Both throw when it fails; call them off the main thread.
 */
object Backup {
    private val TABLES = listOf("samples", "steps", "sleep", "sessions", "routes", "workouts")
    private const val COPY = "restore.db"

    private const val WEEK_MS = 7 * 86_400_000L
    /** Weekly backups kept in the folder. */
    private const val KEEP = 4

    /** After a sync, on a background thread: the weekly copy into the folder you chose. Says so once when it fails. */
    fun autoIfDue(ctx: Context) {
        if (Prefs.backupFolder(ctx) == null || System.currentTimeMillis() - Prefs.backupAt(ctx) < WEEK_MS) return
        try {
            saveToFolder(ctx)
            WatchLink.log("Automatic backup saved")
        } catch (e: Exception) {
            WatchLink.log("Automatic backup failed: ${e.message}")
            if (Prefs.backupFailed(ctx)) return
            Prefs.setBackupFailed(ctx)
            PhoneNotify.show(ctx, PhoneNotify.CHANNEL_REMINDERS, 32, ctx.getString(R.string.auto_backup_failed_title),
                ctx.getString(R.string.auto_backup_failed_text), MainActivity.ROUTE_TODAY)
        }
    }

    /** A new file in the chosen folder; then the oldest of its own files go, never anything else. */
    @Synchronized
    fun saveToFolder(ctx: Context, folder: String? = Prefs.backupFolder(ctx)) {
        val tree = Uri.parse(folder ?: throw IOException("no folder chosen"))
        val r = ctx.contentResolver
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(r, dir, "application/octet-stream", "wristlink-health-" + LocalDate.now() + ".db")
            ?: throw IOException("no access to the folder")
        fun delete(u: Uri) = try { DocumentsContract.deleteDocument(r, u) } catch (e: Exception) { false } // already gone
        try { save(ctx, doc) } catch (e: Exception) { delete(doc); throw e }
        // A new folder only takes over once a backup in it worked.
        if (folder != Prefs.backupFolder(ctx)) Prefs.setBackupFolder(ctx, folder)
        val made = Prefs.backupFiles(ctx) + doc.toString()
        made.dropLast(KEEP).forEach { delete(Uri.parse(it)) }
        Prefs.setBackupDone(ctx, made.takeLast(KEEP))
    }

    @Synchronized
    fun save(ctx: Context, to: Uri) {
        val tmp = File(ctx.cacheDir, "backup.db")
        tmp.delete()
        try {
            // One complete file, also while a sync is writing (a plain copy could miss the newest data).
            HealthDb.get(ctx).writableDatabase.execSQL("VACUUM INTO '" + tmp.path.replace("'", "''") + "'")
            val out = ctx.contentResolver.openOutputStream(to, "wt") ?: throw IOException("no access to the file")
            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        } finally { tmp.delete() }
    }

    /** Adds what the backup has and this phone doesn't; nothing here is changed or removed. Returns how many readings. */
    fun restore(ctx: Context, from: Uri): Int {
        val file = ctx.getDatabasePath(COPY)
        ctx.deleteDatabase(COPY)
        file.parentFile?.mkdirs()
        try {
            val input = ctx.contentResolver.openInputStream(from) ?: throw IOException("no access to the file")
            input.use { i -> file.outputStream().use { i.copyTo(it) } }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val found = DatabaseUtils.longForQuery(db, "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name IN ('samples', 'steps', 'sleep')", null)
                if (found != 3L) throw IOException("not a WristLink backup")
            }
            var added = 0
            HealthDb.openCopy(ctx, COPY).use { helper ->
                val src = helper.writableDatabase
                val dst = HealthDb.get(ctx).writableDatabase
                dst.beginTransaction()
                try {
                    val row = ContentValues()
                    for (t in TABLES) src.rawQuery("SELECT * FROM $t", null).use { c ->
                        while (c.moveToNext()) {
                            row.clear()
                            DatabaseUtils.cursorRowToContentValues(c, row)
                            if (dst.insertWithOnConflict(t, null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1L) added++
                        }
                    }
                    dst.setTransactionSuccessful()
                } finally { dst.endTransaction() }
            }
            return added
        } finally { ctx.deleteDatabase(COPY) }
    }
}
