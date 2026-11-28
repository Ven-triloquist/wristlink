package dev.wristlink.exercise

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exercises, guided workouts and breathing patterns, read from assets/exercises.json.
 * Texts are stored in English and Dutch; [lang] picks the one matching the app language.
 */
object Library {

    class Text(val name: String, val steps: List<String>, val tip: String, val muscles: String)

    class Exercise(
        val id: String,
        val category: String, // cardio, strength, stretch
        val front: Boolean,
        val anchor: String,
        val prop: String,
        val beatMs: Int,
        val hold: Float,
        val frames: List<Pose>,
        private val texts: Map<String, Text>,
    ) {
        fun text(ctx: Context): Text = textFor(lang(ctx))
        fun textFor(lang: String): Text = texts[lang] ?: texts.getValue("en")
        val geometry by lazy { FigureGeometry(this) }
    }

    class Workout(
        val id: String,
        val category: String, // quick, cardio, full, stretch
        val workSec: Int,
        val restSec: Int,
        val rounds: Int,
        val items: List<String>,
        private val names: Map<String, Pair<String, String>>,
    ) {
        fun name(ctx: Context) = (names[lang(ctx)] ?: names.getValue("en")).first
        fun about(ctx: Context) = (names[lang(ctx)] ?: names.getValue("en")).second
        val totalSeconds get() = items.size * rounds * workSec + (items.size * rounds - 1) * restSec
        fun exercises(): List<Exercise> = items.mapNotNull { exercise(it) }
    }

    enum class Phase { IN, IN2, HOLD, OUT, HOLD_OUT }

    class Breathing(
        val id: String,
        val minutes: Int,
        val phases: List<Pair<Phase, Float>>,
        private val names: Map<String, Pair<String, String>>,
    ) {
        fun name(ctx: Context) = (names[lang(ctx)] ?: names.getValue("en")).first
        fun about(ctx: Context) = (names[lang(ctx)] ?: names.getValue("en")).second
        val cycleSeconds get() = phases.sumOf { it.second.toDouble() }.toFloat()
    }

    @Volatile private var loaded: Triple<List<Exercise>, List<Workout>, List<Breathing>>? = null

    fun init(ctx: Context) {
        if (loaded != null) return
        synchronized(this) {
            if (loaded == null) loaded = parse(ctx.assets.open("exercises.json").bufferedReader().use { it.readText() })
        }
    }

    val exercises: List<Exercise> get() = loaded?.first.orEmpty()
    val workouts: List<Workout> get() = loaded?.second.orEmpty()
    val breathing: List<Breathing> get() = loaded?.third.orEmpty()

    fun exercise(id: String) = exercises.firstOrNull { it.id == id }
    fun workout(id: String) = workouts.firstOrNull { it.id == id }
    fun breathingPattern(id: String) = breathing.firstOrNull { it.id == id }

    /** A one-exercise "workout" for practising a single exercise from the library. */
    fun practice(ex: Exercise, seconds: Int = 45) = Workout(
        "practice:" + ex.id, ex.category, seconds, 0, 1, listOf(ex.id),
        listOf("en", "nl").associateWith { ex.textFor(it).name to "" },
    )

    fun lang(ctx: Context): String =
        if (ctx.resources.configuration.locales[0].language == "nl") "nl" else "en"

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    private fun names(o: JSONObject) = mapOf(
        "en" to (o.getJSONObject("en").getString("name") to o.getJSONObject("en").optString("about")),
        "nl" to (o.getJSONObject("nl").getString("name") to o.getJSONObject("nl").optString("about")),
    )

    private fun parse(json: String): Triple<List<Exercise>, List<Workout>, List<Breathing>> {
        val root = JSONObject(json)
        val ex = root.getJSONArray("exercises").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val front = o.getString("view") == "front"
                Exercise(
                    o.getString("id"), o.getString("cat"), front, o.getString("anchor"), o.optString("prop"),
                    o.getInt("beat"), o.getDouble("hold").toFloat(),
                    o.getJSONArray("frames").strings().map { Pose.parse(it, front) },
                    listOf("en", "nl").associateWith { l ->
                        val t = o.getJSONObject(l)
                        Text(t.getString("name"), t.getJSONArray("steps").strings(), t.getString("tip"), t.getString("muscles"))
                    },
                )
            }
        }
        val wo = root.getJSONArray("workouts").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Workout(o.getString("id"), o.getString("cat"), o.getInt("work"), o.getInt("rest"), o.getInt("rounds"),
                    o.getJSONArray("items").strings(), names(o))
            }
        }
        val br = root.getJSONArray("breathing").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val ph = o.getJSONArray("phases").let { p ->
                    (0 until p.length()).map { k ->
                        val step = p.getJSONArray(k)
                        val kind = when (step.getString(0)) {
                            "in" -> Phase.IN; "in2" -> Phase.IN2; "hold" -> Phase.HOLD; "out" -> Phase.OUT; else -> Phase.HOLD_OUT
                        }
                        kind to step.getDouble(1).toFloat()
                    }
                }
                Breathing(o.getString("id"), o.getInt("minutes"), ph, names(o))
            }
        }
        return Triple(ex, wo, br)
    }
}
