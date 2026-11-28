package dev.wristlink

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Checklist of installed apps; checked apps get their notifications forwarded to the watch.
 * Long-press an app to set the watch icon it uses.
 */
class AppsActivity : Activity() {

    private class AppEntry(val pkg: String, val label: String, var icon: Int, var custom: Boolean) {
        override fun toString() = "$label\nicon %04x".format(icon) + if (custom) " (set by you)" else ""
    }

    private lateinit var adapter: ArrayAdapter<AppEntry>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        root.addView(TextView(this).apply {
            text = "Tick apps to forward. Long-press an app to choose its watch icon (use the icon tour to find IDs)."
            setPadding(dp(16), dp(12), dp(16), dp(8))
        })
        val list = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        thread {
            val pm = packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val selected = Prefs.apps(this)
            val apps = pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName }
                .distinct()
                .filter { it != packageName }
                .map {
                    AppEntry(
                        it, pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString(),
                        Prefs.iconFor(this, it), Prefs.appIcon(this, it) != null,
                    )
                }
                .sortedWith(compareBy<AppEntry> { it.pkg !in selected }.thenBy { it.label.lowercase() })
            runOnUiThread {
                adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, apps)
                list.adapter = adapter
                apps.forEachIndexed { i, a -> list.setItemChecked(i, a.pkg in selected) }
                list.setOnItemClickListener { _, _, pos, _ ->
                    Prefs.setApp(this, apps[pos].pkg, list.isItemChecked(pos))
                }
                list.setOnItemLongClickListener { _, _, pos, _ -> editIcon(apps[pos]); true }
            }
        }
    }

    private fun editIcon(app: AppEntry) {
        val known = WatchLink.icons
        val field = EditText(this).apply {
            setText("%04x".format(app.icon)); typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            if (known.isNotEmpty()) addView(TextView(this@AppsActivity).apply {
                text = "IDs your watch knows (* = no picture on the watch): " +
                    known.joinToString(" ") { "%04x".format(it) + if (it in WatchLink.missingIcons) "*" else "" }
                typeface = Typeface.MONOSPACE; textSize = 12f
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Watch icon for ${app.label}")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val id = field.text.toString().trim().toIntOrNull(16)
                if (id == null || id !in 0..0xFFFF) { toast("Icon ID must be hex, e.g. 038d"); return@setPositiveButton }
                Prefs.setAppIcon(this, app.pkg, id)
                app.icon = id; app.custom = true; adapter.notifyDataSetChanged()
            }
            .setNeutralButton("Reset") { _, _ ->
                Prefs.setAppIcon(this, app.pkg, null)
                app.icon = Prefs.iconFor(this, app.pkg); app.custom = false; adapter.notifyDataSetChanged()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
