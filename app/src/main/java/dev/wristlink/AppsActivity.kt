package dev.wristlink

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.ListView
import kotlin.concurrent.thread

/** Checklist of installed apps; checked apps get their notifications forwarded to the watch. */
class AppsActivity : Activity() {

    private data class AppEntry(val pkg: String, val label: String) {
        override fun toString() = label
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val list = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        list.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        setContentView(list)

        thread {
            val pm = packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val selected = Prefs.apps(this)
            val apps = pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName }
                .distinct()
                .filter { it != packageName }
                .map { AppEntry(it, pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString()) }
                .sortedWith(compareBy<AppEntry> { it.pkg !in selected }.thenBy { it.label.lowercase() })
            runOnUiThread {
                list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, apps)
                apps.forEachIndexed { i, a -> list.setItemChecked(i, a.pkg in selected) }
                list.setOnItemClickListener { _, _, pos, _ ->
                    Prefs.setApp(this, apps[pos].pkg, list.isItemChecked(pos))
                }
            }
        }
    }
}
