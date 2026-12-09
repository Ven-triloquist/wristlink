package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Weather on the watch. Off until you switch it on in WristLink: it then sends your approximate
 * location (rounded to about 1 km) to the free Open-Meteo service, once an hour while the watch is
 * connected and whenever the watch asks (event 07 40 0e). Nothing else leaves the phone.
 * Watch format: V3 0x003A, decoded from the official app (451 bytes: 36-byte header, 48 hours,
 * 7 days, city name, 48 hourly extras; temperatures +100).
 */
@SuppressLint("StaticFieldLeak")
object Weather {
    const val CMD = 0x003A
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var lastSent = 0L

    fun on(c: Context) = Prefs.wBool(c, "weatherOn", false)
    fun setOn(c: Context, v: Boolean) {
        Prefs.setWBool(c, "weatherOn", v)
        WatchLink.sendSetting(Ido.bytes(0x03, 0x2D, if (v) 0xAA else 0x55, 0, 0, 0), "weather " + if (v) "on" else "off")
        if (v) push(c.applicationContext, force = true)
    }

    fun pushIfOn(c: Context) { if (on(c)) push(c.applicationContext, force = false) }

    /** The watch asked for fresh weather. */
    fun onWatchAsks(c: Context) { if (on(c)) push(c.applicationContext, force = true) }

    private val hourly = object : Runnable {
        override fun run() {
            val c = appCtx ?: return
            if (on(c) && WatchLink.state == WatchLink.State.CONNECTED) push(c, force = true)
            main.postDelayed(this, 60 * 60_000L)
        }
    }
    private var appCtx: Context? = null

    fun push(c: Context, force: Boolean) {
        appCtx = c
        main.removeCallbacks(hourly); main.postDelayed(hourly, 60 * 60_000L)
        if (!force && System.currentTimeMillis() - lastSent < 30 * 60_000L) return
        val loc = location(c) ?: run { WatchLink.log("Weather: no location yet (allow location for WristLink)"); return }
        io.execute {
            try {
                val lat = "%.2f".format(Locale.ROOT, loc.latitude)
                val lon = "%.2f".format(Locale.ROOT, loc.longitude)
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,is_day,uv_index" +
                    "&hourly=temperature_2m,weather_code,precipitation_probability,uv_index,wind_speed_10m,is_day" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=9"
                val json = JSONObject(get(url))
                val city = cityName(c, loc)
                val payload = build(json, city)
                main.post {
                    WatchLink.sendV3(CMD, payload, "weather")
                    lastSent = System.currentTimeMillis()
                }
            } catch (e: Exception) {
                main.post { WatchLink.log("Weather: couldn’t fetch (${e.javaClass.simpleName})") }
            }
        }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "WristLink")
        return conn.inputStream.bufferedReader().use { it.readText() }.also { conn.disconnect() }
    }

    @SuppressLint("MissingPermission")
    private fun location(c: Context): Location? {
        if (c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = c.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: Exception) { null } }
            .maxByOrNull { it.time }
    }

    @Suppress("DEPRECATION")
    private fun cityName(c: Context, loc: Location): String = try {
        Geocoder(c, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.locality.orEmpty()
    } catch (e: Exception) { "" }

    /** WMO weather code (Open-Meteo) → the watch's weather type. */
    private fun type(wmo: Int, day: Boolean): Int = when (wmo) {
        0 -> if (day) 0x01 else 0x0B
        1, 2 -> if (day) 0x02 else 0x0C
        3 -> 0x03
        45, 48 -> 0x11
        51, 53, 55, 61, 63 -> 0x04
        56, 57, 66, 67 -> 0x08
        65 -> 0x05
        71, 73, 75, 77, 85, 86 -> 0x07
        80, 81, 82 -> 0x12
        95, 96, 99 -> 0x06
        else -> 0x00
    }

    private fun t100(v: Double) = (v.roundToInt() + 100).coerceIn(0, 255)

    private fun beaufort(kmh: Double) = listOf(1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118).indexOfFirst { kmh < it }.let { if (it < 0) 12 else it }

    private fun build(j: JSONObject, city: String): ByteArray {
        val cur = j.getJSONObject("current")
        val h = j.getJSONObject("hourly")
        val d = j.getJSONObject("daily")
        val now = LocalDateTime.now()
        val hTimes = h.getJSONArray("time")
        // First hourly entry: the next full hour.
        val nextHour = now.withMinute(0).withSecond(0).withNano(0).plusHours(1).toString().substring(0, 13)
        var start = 0
        while (start < hTimes.length() && !hTimes.getString(start).startsWith(nextHour)) start++
        if (start >= hTimes.length()) start = 0
        fun hd(key: String, i: Int) = h.getJSONArray(key).optDouble((start + i).coerceAtMost(hTimes.length() - 1), 0.0)
        fun hi(key: String, i: Int) = h.getJSONArray(key).optInt((start + i).coerceAtMost(hTimes.length() - 1), 0)

        val day = cur.optInt("is_day", 1) == 1
        val todayMax = d.getJSONArray("temperature_2m_max").optDouble(0)
        val todayMin = d.getJSONArray("temperature_2m_min").optDouble(0)
        val rise = d.getJSONArray("sunrise").optString(0, "T06:00").substringAfter('T')
        val set = d.getJSONArray("sunset").optString(0, "T18:00").substringAfter('T')
        val name = IdoV3.utf8Prefix(city, 40)

        val header = Ido.bytes(
            3, now.monthValue, now.dayOfMonth, now.hour, now.minute, now.second, now.dayOfWeek.value % 7,
            type(cur.optInt("weather_code"), day), t100(cur.optDouble("temperature_2m")), t100(todayMax), t100(todayMin),
            0, 0, hi("precipitation_probability", 0), 0, cur.optInt("relative_humidity_2m").coerceIn(0, 100), 0,
            cur.optDouble("uv_index", 0.0).roundToInt().coerceIn(0, 15), beaufort(cur.optDouble("wind_speed_10m", 0.0)),
            48, 7, name.size, 0x0C, 0, 0, 0, 0, 48, 0, 0, 0, 0,
            rise.substringBefore(':').toIntOrNull() ?: 6, rise.substringAfter(':').toIntOrNull() ?: 0,
            set.substringBefore(':').toIntOrNull() ?: 18, set.substringAfter(':').toIntOrNull() ?: 0,
        )
        var out = header
        for (i in 0 until 48) out += Ido.bytes(type(hi("weather_code", i), hi("is_day", i) == 1), t100(hd("temperature_2m", i)),
            hi("precipitation_probability", i).coerceIn(0, 100))
        for (i in 1..7) out += Ido.bytes(type(d.getJSONArray("weather_code").optInt(i), true),
            t100(d.getJSONArray("temperature_2m_max").optDouble(i)), t100(d.getJSONArray("temperature_2m_min").optDouble(i)))
        out += name
        for (i in 0 until 48) out += Ido.bytes(hd("uv_index", i).roundToInt().coerceIn(0, 15), 0,
            hd("wind_speed_10m", i).roundToInt().coerceIn(0, 255), 0, 0)
        return out
    }
}
