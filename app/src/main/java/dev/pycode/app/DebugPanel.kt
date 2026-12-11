package dev.pycode.app

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray

/** Variables / Call Stack / Watch views. Shows only values reported by the real tracer. */
class DebugPanel(ctx: Context, private val onFrameClick: (String, Int) -> Unit, private val onAddWatch: () -> Unit, private val onRemoveWatch: (String) -> Unit) : ScrollView(ctx) {
    private val box = linear(ctx)
    var mode = "vars"; private set
    private var vars = JSONArray(); private var stack = JSONArray(); private var watch = JSONArray()
    val watches = ArrayList<String>()

    init { addView(box, LayoutParams(MATCH, WRAP)); setBackgroundColor(context.color(R.color.bg_panel)); render() }

    fun setMode(m: String) { mode = m; render() }
    fun update(v: JSONArray, s: JSONArray, w: JSONArray) { vars = v; stack = s; watch = w; render() }
    fun updateWatch(w: JSONArray) { watch = w; render() }
    fun clear() { vars = JSONArray(); stack = JSONArray(); watch = JSONArray(); render() }

    private fun row(a: String, b: String, c: String? = null, click: (() -> Unit)? = null): View = linear(context, false).apply {
        pad(10, 6, 10, 6)
        addView(label(context, a, 13f, R.color.accent, true), lp(0, WRAP, 0.3f))
        addView(label(context, b, 13f, R.color.text, true), lp(0, WRAP, 0.7f))
        if (click != null) setOnClickListener { click() }
        if (c != null) setOnLongClickListener { onRemoveWatch(c); true }
    }

    private fun render() {
        box.removeAllViews()
        when (mode) {
            "vars" -> if (vars.length() == 0) box.addView(label(context, "Variables appear here while the debugger is paused.", 13f, R.color.text_secondary).apply { pad(10, 10, 10, 10) })
            else for (i in 0 until vars.length()) vars.getJSONObject(i).let { box.addView(row(it.getString("name"), it.getString("value") + "  : " + it.getString("type"))) }
            "stack" -> if (stack.length() == 0) box.addView(label(context, "Call stack appears here while paused.", 13f, R.color.text_secondary).apply { pad(10, 10, 10, 10) })
            else for (i in 0 until stack.length()) stack.getJSONObject(i).let { o ->
                val f = o.getString("file"); val l = o.getInt("line")
                box.addView(row(o.getString("name"), "${f.substringAfterLast('/')}:$l") { onFrameClick(f, l) })
            }
            else -> {
                box.addView(label(context, "+ Add watch expression", 14f, R.color.accent).apply { pad(10, 10, 10, 10); setOnClickListener { onAddWatch() } })
                for (i in 0 until watch.length()) watch.getJSONObject(i).let { box.addView(row(it.getString("expr"), it.getString("value"), it.getString("expr"))) }
                if (watches.isNotEmpty()) box.addView(label(context, "Long-press a watch to remove it.", 11f, R.color.text_secondary).apply { pad(10, 4, 10, 4) })
            }
        }
    }
}
