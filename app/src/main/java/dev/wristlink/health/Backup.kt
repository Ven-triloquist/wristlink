package dev.wristlink.health

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File
import java.io.IOException

/**
 * All health data in one file you keep yourself, for a new or reset phone (Android's own backup is off, so nothing
 * leaves the phone unasked). Both throw when it fails; call them off the main thread.
 */
object Backup {
    private val TABLES = listOf("samples", "steps", "sleep", "sessions", "routes", "workouts")
    private const val COPY = "restore.db"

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
