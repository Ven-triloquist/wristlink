package dev.wristlink.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.ZoneId

/** Local store for synced health data. Everything stays on the phone. */
class HealthDb private constructor(ctx: Context, name: String = "health.db") : SQLiteOpenHelper(ctx, name, null, 5) {

    companion object {
        @Volatile private var instance: HealthDb? = null
        fun get(ctx: Context) = instance ?: synchronized(this) {
            instance ?: HealthDb(ctx.applicationContext).also { instance = it }
        }
        /** A backup copied next to the real one; opening it brings an older backup up to date. */
        fun openCopy(ctx: Context, name: String) = HealthDb(ctx.applicationContext, name)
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
        createWorkouts(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createSessions(db)
        if (oldVersion < 3) createRoutes(db)
        if (oldVersion < 4) createWorkouts(db)
        if (oldVersion == 4) db.execSQL("ALTER TABLE workouts ADD COLUMN cadence TEXT")
    }

    /** Workouts recorded by the watch itself (health sync type 04). */
    private fun createWorkouts(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS workouts (start INTEGER PRIMARY KEY, sport INTEGER, seconds INTEGER, steps INTEGER, " +
                "kcal INTEGER, distance INTEGER, avg_hr INTEGER, max_hr INTEGER, hr TEXT, cadence TEXT)"
        )
    }

    fun addWorkout(w: WatchWorkouts.Workout) {
        writableDatabase.insertWithOnConflict("workouts", null, ContentValues().apply {
            put("start", w.start); put("sport", w.sport); put("seconds", w.seconds); put("steps", w.steps)
            put("kcal", w.kcal); put("distance", w.distanceM); put("avg_hr", w.avgHr); put("max_hr", w.maxHr)
            put("hr", w.hr.joinToString(","))
            put("cadence", w.cadence.joinToString(","))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recentWorkouts(limit: Int): List<WatchWorkouts.Workout> = readableDatabase.rawQuery(
        "SELECT start, sport, seconds, steps, kcal, distance, avg_hr, max_hr, hr, cadence FROM workouts ORDER BY start DESC LIMIT $limit", null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(WatchWorkouts.Workout(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4),
                c.getInt(5), c.getInt(6), c.getInt(7), c.getString(8).orEmpty().split(',').mapNotNull { it.toIntOrNull() },
                c.getString(9).orEmpty().split(',').mapNotNull { it.toIntOrNull() }))
        }
    }

    fun workoutsBetween(from: Long, to: Long): List<WatchWorkouts.Workout> =
        recentWorkouts(500).filter { it.start in from until to }

    /**
     * Outdoor walks recorded with the phone's GPS (times in epoch seconds). Points are "lat,lon;…",
     * or "lat,lon,t;…" since 0.21.0, t = seconds after the start (for splits and speed).
     */
    private fun createRoutes(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS routes (start INTEGER PRIMARY KEY, end_time INTEGER, distance INTEGER, points TEXT)")
    }

    /** times: seconds after the start for each point; null for walks saved before 0.21.0. */
    class Route(val start: Long, val end: Long, val distance: Int, val points: List<Pair<Double, Double>>, val times: List<Int>? = null)

    fun addRoute(start: Long, end: Long, distance: Int, points: String) {
        writableDatabase.insertWithOnConflict("routes", null, ContentValues().apply {
            put("start", start); put("end_time", end); put("distance", distance); put("points", points)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Distance and points (as stored) of the route that began at [start], to go on with it. */
    fun routeText(start: Long): Pair<Int, String>? = readableDatabase.rawQuery(
        "SELECT distance, points FROM routes WHERE start = ?", arrayOf("$start"),
    ).use { c -> if (c.moveToNext()) c.getInt(0) to c.getString(1).orEmpty() else null }

    fun recentRoutes(limit: Int): List<Route> = readableDatabase.rawQuery(
        "SELECT start, end_time, distance, points FROM routes ORDER BY start DESC LIMIT $limit", null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                val pts = ArrayList<Pair<Double, Double>>()
                val times = ArrayList<Int>()
                c.getString(3).orEmpty().split(';').forEach { p ->
                    val f = p.split(',')
                    val lat = f.getOrNull(0)?.toDoubleOrNull(); val lon = f.getOrNull(1)?.toDoubleOrNull()
                    if (lat != null && lon != null) { pts += lat to lon; f.getOrNull(2)?.toIntOrNull()?.let { times += it } }
                }
                add(Route(c.getLong(0), c.getLong(1), c.getInt(2), pts, times.takeIf { it.size == pts.size && it.isNotEmpty() }))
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

    fun recentSessions(limit: Int): List<Session> = readableDatabase.rawQuery(
        "SELECT time, kind, ref, seconds FROM sessions ORDER BY time DESC LIMIT $limit", null,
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

    fun deleteSample(s: HealthParser.Sample) =
        writableDatabase.delete("samples", "type = ? AND time = ?", arrayOf("${s.type}", "${s.time}"))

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
