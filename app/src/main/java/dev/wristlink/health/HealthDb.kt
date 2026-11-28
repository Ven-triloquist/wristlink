package dev.wristlink.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.ZoneId

/** Local store for synced health data. Everything stays on the phone. */
class HealthDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "health.db", null, 1) {

    companion object {
        @Volatile private var instance: HealthDb? = null
        fun get(ctx: Context) = instance ?: synchronized(this) {
            instance ?: HealthDb(ctx.applicationContext).also { instance = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE samples (type INTEGER, time INTEGER, value INTEGER, PRIMARY KEY (type, time))")
        db.execSQL("CREATE TABLE steps (time INTEGER PRIMARY KEY, steps INTEGER, distance INTEGER, kcal INTEGER, active_kcal INTEGER)")
        db.execSQL(
            "CREATE TABLE sleep (start INTEGER PRIMARY KEY, end_time INTEGER, total INTEGER, awake INTEGER, light INTEGER, " +
                "deep INTEGER, rem INTEGER, score INTEGER, stages TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Stores one parsed reply; returns how many rows it carried. */
    fun store(r: HealthParser.Result): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            r.samples.forEach {
                db.insertWithOnConflict("samples", null, ContentValues().apply {
                    put("type", it.type); put("time", it.time); put("value", it.value)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            r.steps.forEach {
                db.insertWithOnConflict("steps", null, ContentValues().apply {
                    put("time", it.time); put("steps", it.steps); put("distance", it.distanceM)
                    put("kcal", it.kcal); put("active_kcal", it.activeKcal)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            r.sleep?.let {
                db.insertWithOnConflict("sleep", null, ContentValues().apply {
                    put("start", it.start); put("end_time", it.end); put("total", it.totalMin); put("awake", it.awakeMin)
                    put("light", it.lightMin); put("deep", it.deepMin); put("rem", it.remMin); put("score", it.score)
                    put("stages", it.stages.joinToString(",") { (s, m) -> "$s:$m" })
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return r.samples.size + r.steps.size + (if (r.sleep != null) 1 else 0)
    }

    // ---- queries for one calendar day ----

    private fun bounds(day: LocalDate): Pair<Long, Long> {
        val z = ZoneId.systemDefault()
        return day.atStartOfDay(z).toEpochSecond() to day.plusDays(1).atStartOfDay(z).toEpochSecond()
    }

    fun samples(type: Int, day: LocalDate): List<HealthParser.Sample> {
        val (a, b) = bounds(day)
        return readableDatabase.rawQuery(
            "SELECT time, value FROM samples WHERE type = ? AND time >= ? AND time < ? ORDER BY time",
            arrayOf(type.toString(), a.toString(), b.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(HealthParser.Sample(type, c.getLong(0), c.getInt(1))) } }
    }

    fun steps(day: LocalDate): List<HealthParser.StepSlot> {
        val (a, b) = bounds(day)
        return readableDatabase.rawQuery(
            "SELECT time, steps, distance, kcal, active_kcal FROM steps WHERE time >= ? AND time < ? ORDER BY time",
            arrayOf(a.toString(), b.toString()),
        ).use { c ->
            buildList { while (c.moveToNext()) add(HealthParser.StepSlot(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4))) }
        }
    }

    /** The sleep that ended on [day] (the night before it). */
    fun sleep(day: LocalDate): HealthParser.SleepSession? {
        val (a, b) = bounds(day)
        return readableDatabase.rawQuery(
            "SELECT start, end_time, total, awake, light, deep, rem, score, stages FROM sleep " +
                "WHERE end_time >= ? AND end_time < ? ORDER BY total DESC LIMIT 1",
            arrayOf(a.toString(), b.toString()),
        ).use { c ->
            if (!c.moveToFirst()) null else HealthParser.SleepSession(
                c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7),
                c.getString(8).orEmpty().split(',').mapNotNull { part ->
                    val (s, m) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                    (s.toIntOrNull() ?: return@mapNotNull null) to (m.toIntOrNull() ?: return@mapNotNull null)
                },
            )
        }
    }
}
