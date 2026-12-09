package dev.wristlink.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.ZoneId

/** Local store for synced health data. Everything stays on the phone. */
class HealthDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "health.db", null, 3) {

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
        createSessions(db)
        createRoutes(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createSessions(db)
        if (oldVersion < 3) createRoutes(db)
    }

    /** Outdoor walks recorded with the phone's GPS (times in epoch seconds, points "lat,lon;…"). */
    private fun createRoutes(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS routes (start INTEGER PRIMARY KEY, end_time INTEGER, distance INTEGER, points TEXT)")
    }

    class Route(val start: Long, val end: Long, val distance: Int, val points: List<Pair<Double, Double>>)

    fun addRoute(start: Long, end: Long, distance: Int, points: String) {
        writableDatabase.insertWithOnConflict("routes", null, ContentValues().apply {
            put("start", start); put("end_time", end); put("distance", distance); put("points", points)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recentRoutes(limit: Int): List<Route> = readableDatabase.rawQuery(
        "SELECT start, end_time, distance, points FROM routes ORDER BY start DESC LIMIT $limit", null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                val pts = c.getString(3).orEmpty().split(';').mapNotNull { p ->
                    val ll = p.split(',')
                    if (ll.size == 2) ll[0].toDoubleOrNull()?.let { a -> ll[1].toDoubleOrNull()?.let { b -> a to b } } else null
                }
                add(Route(c.getLong(0), c.getLong(1), c.getInt(2), pts))
            }
        }
    }

    /** Workouts and breathing sessions done in the app. */
    private fun createSessions(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sessions (time INTEGER PRIMARY KEY, kind TEXT, ref TEXT, seconds INTEGER)")
    }

    class Session(val time: Long, val kind: String, val ref: String, val seconds: Int)

    fun addSession(time: Long, kind: String, ref: String, seconds: Int) {
        writableDatabase.insertWithOnConflict("sessions", null, ContentValues().apply {
            put("time", time); put("kind", kind); put("ref", ref); put("seconds", seconds)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun sessionsBetween(from: Long, to: Long): List<Session> = readableDatabase.rawQuery(
        "SELECT time, kind, ref, seconds FROM sessions WHERE time >= ? AND time < ? ORDER BY time",
        arrayOf(from.toString(), to.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(Session(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3))) } }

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

    fun samples(type: Int, day: LocalDate): List<HealthParser.Sample> = bounds(day).let { (a, b) -> samplesBetween(type, a, b) }

    fun samplesBetween(type: Int, from: Long, to: Long): List<HealthParser.Sample> = readableDatabase.rawQuery(
        "SELECT time, value FROM samples WHERE type = ? AND time >= ? AND time < ? ORDER BY time",
        arrayOf(type.toString(), from.toString(), to.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(HealthParser.Sample(type, c.getLong(0), c.getInt(1))) } }

    fun steps(day: LocalDate): List<HealthParser.StepSlot> = bounds(day).let { (a, b) -> stepsBetween(a, b) }

    fun stepsBetween(from: Long, to: Long): List<HealthParser.StepSlot> = readableDatabase.rawQuery(
        "SELECT time, steps, distance, kcal, active_kcal FROM steps WHERE time >= ? AND time < ? ORDER BY time",
        arrayOf(from.toString(), to.toString()),
    ).use { c ->
        buildList { while (c.moveToNext()) add(HealthParser.StepSlot(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4))) }
    }

    /** The sleep that ended on [day] (the night before it). */
    fun sleep(day: LocalDate): HealthParser.SleepSession? = bounds(day).let { (a, b) -> sleepsBetween(a, b).maxByOrNull { it.totalMin } }

    /** Sleep sessions that ended between [from] and [to], oldest first. */
    fun sleepsBetween(from: Long, to: Long): List<HealthParser.SleepSession> = readableDatabase.rawQuery(
        "SELECT start, end_time, total, awake, light, deep, rem, score, stages FROM sleep " +
            "WHERE end_time >= ? AND end_time < ? ORDER BY end_time",
        arrayOf(from.toString(), to.toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                HealthParser.SleepSession(
                    c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7),
                    c.getString(8).orEmpty().split(',').mapNotNull { part ->
                        val (st, m) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                        (st.toIntOrNull() ?: return@mapNotNull null) to (m.toIntOrNull() ?: return@mapNotNull null)
                    },
                )
            )
        }
    }
}
