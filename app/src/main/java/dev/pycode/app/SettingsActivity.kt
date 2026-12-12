package dev.pycode.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.pm.PackageInfoCompat
import com.chaquo.python.Python
import dev.pycode.app.data.Prefs
import org.json.JSONObject

/** Settings: every row reads/writes Prefs, so everything persists. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var box: LinearLayout
    private var section: String? = null
    private var card: LinearLayout? = null

    private class Sec(val key: String, val desc: String, val icon: Int, val hex: String)
    private val sections = listOf(
        Sec("Appearance", "Theme, font and size", R.drawable.ic_s_palette, "#A78BFA"),
        Sec("Editor", "Suggestions, indentation, brackets", R.drawable.ic_s_code, "#4D8DF7"),
        Sec("Keyboard", "Shortcuts and extra keys", R.drawable.ic_m_keys, "#FFB347"),
        Sec("Output", "Run output and split view", R.drawable.ic_terminal, "#FFD43B"),
        Sec("Files", "Autosave and backups", R.drawable.ic_folder, "#35D6A0"),
        Sec("Run & Debug", "Working folder, time limit", R.drawable.ic_m_bug, "#FF6B6B"),
        Sec("Python", "Version and packages", R.drawable.ic_m_pkg, "#FF9F43"),
        Sec("Privacy", "Your data, policy, reset", R.drawable.ic_s_lock, "#2FB8E6"),
        Sec("About", "Version, help, licenses", R.drawable.ic_s_info, "#94A3B8"),
    )

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        section = intent.getStringExtra("section")
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }
        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(4, 0, 16, 0) }
        bar.addView(TextView(this).apply { text = "←"; textSize = 24f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true; setOnClickListener { finish() } }, lp(dp(52), dp(52)))
        bar.addView(label(this, section ?: "Settings", 19f).apply { setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        root.addView(bar, lp(MATCH, dp(52)))
        box = linear(this).apply { pad(16, 4, 16, 28) }
        root.addView(ScrollView(this).apply { addView(box) }, lp(MATCH, 0, 1f))
        setContentView(root); build()
    }

    // ---------------------------------------------------------------------------------------------- pages
    private fun build() {
        box.removeAllViews(); card = null
        val sec = section
        if (sec == null) { mainPage(); return }
        when (sec) {
            "Appearance" -> {
                group("Theme")
                Themes.names.forEach { themeRow(it) }
                group("Text")
                choiceL("Editor font", "Font used for code", "fontFamily", "monospace",
                    listOf("Monospace (default)" to "monospace", "Droid Sans Mono" to "'Droid Sans Mono', monospace", "Courier New" to "'Courier New', monospace"))
                stepper("Font size", "Size of the code text", "fontSize", 14, 6, 40, 1, { "$it px" })
                stepper("Line spacing", "Space between lines", "lineSpacing", 140, 100, 250, 10, { "$it%" })
                toggle("Wrap long lines", "Continue long lines on the next row", "wrap", false)
            }
            "Editor" -> {
                group("Suggestions")
                toggle("Autocomplete", "Show suggestions while you type", "autocomplete", true)
                group("Typing")
                toggle("Auto indentation", "Keep the indent on a new line", "autoIndent", true)
                toggle("Auto-close brackets", "Type ( and get ( ) automatically", "autoBrackets", true)
                toggle("Auto-close quotes", "Type \" and get \" \" automatically", "autoQuotes", true)
                stepper("Tab size", "Spaces for one indent", "tabSize", 4, 1, 8, 1, { "$it" }, listOf("indentWidth"))
                toggle("Format on save", "Tidy .py files when saving", "formatOnSave", false)
                group("Display")
                toggle("Line numbers", "", "lineNumbers", true)
                toggle("Code folding", "Collapse blocks with the arrows", "folding", true)
                toggle("Indentation guides", "Thin lines that show the indent", "guides", true)
                toggle("Highlight current line", "", "activeLine", true)
            }
            "Keyboard" -> {
                group("External keyboard")
                toggle("Use keyboard shortcuts", "Ctrl+S, F5 and more with a Bluetooth / USB keyboard", "hwShortcuts", true)
                link("Keyboard shortcuts", "See and change every shortcut") { startActivity(Intent(this, ShortcutsActivity::class.java)) }
                info("Keyboard status", if (InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && it.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC } == true }) "External keyboard connected" else "No external keyboard")
                group("On screen")
                toggle("Extra keys bar", "Tab ( ) [ ] { } … above the keyboard", "extraKeys", true)
            }
            "Output" -> {
                group("Run output")
                stepper("Font size", "Size of the output text", "termFontSize", 14, 8, 28, 1, { "$it px" })
                toggle("Clear before each run", "Start with an empty output every time", "clearOnRun", true)
                toggle("Split view", "Show the output under the editor instead of a full page", "splitDefault", false)
            }
            "Files" -> {
                group("Saving")
                toggle("Auto save", "Save automatically while you type", "autosave", true)
                stepper("Auto save delay", "Wait this long after you stop typing", "autosaveDelay", 1500, 500, 10000, 500, { "${it / 1000.0} s" })
                toggle("Backup before overwrite", "Keep a copy before replacing or deleting a file", "backupOnOverwrite", true)
                group("Storage")
                val ws = Workspace(this)
                info("Used by PyCode", fmtBytes(dirSize(filesDir)))
                action("Clear recent files", "") { Prefs.db().recent().clear(); toast("Cleared") }
                action("Delete backups", "${ws.backupDir.list()?.size ?: 0} saved") { Dialogs.confirm(this, "Delete all backups?", "This cannot be undone.", "Delete") { ws.backupDir.listFiles()?.forEach { it.deleteRecursively() }; build() } }
            }
            "Run & Debug" -> {
                group("Running")
                choiceL("Run from", "Folder the program starts in", "cwdMode", "file", listOf("The script's folder" to "file", "The project folder" to "project"))
                stepper("Time limit", "Stop a program that runs too long", "timeLimit", 0, 0, 86400, 30, { if (it == 0) "Off" else "$it s" })
                group("Debugger")
                toggle("Stop on the first line", "Pause at the start when debugging", "debugStopOnEntry", false)
                info("How to debug", "Press Ctrl+F5 on a keyboard. Normal Run does not trace lines.")
            }
            "Python" -> {
                val pi = try { JSONObject(Python.getInstance().getModule("pycode_runner").callAttr("python_info").toString()) } catch (_: Throwable) { JSONObject() }
                group("Runtime")
                info("Python", pi.optString("version")); info("Device", Pkg.abi)
                group("Packages")
                info("Installed packages use", fmtBytes(Pkg.storage()))
                link("Package Manager", "Install, update and remove packages") { startActivity(Intent(this, PackagesActivity::class.java)) }
            }
            "Privacy" -> {
                group("Your data")
                info("Stays on your phone", "No account, no tracking, no uploads.")
                info("Run only trusted code", "Python programs run on your device with the app's own permissions.")
                link("Privacy Policy", "What the app does and which permissions it uses") { startActivity(Intent(this, PrivacyActivity::class.java)) }
                group("Clean up")
                action("Clear app cache", "") { cacheDir.deleteRecursively(); toast("Cache cleared") }
                action("Reset all settings", "Your files are kept") { Dialogs.confirm(this, "Reset settings?", "Settings go back to defaults. Files are kept.", "Reset") { Prefs.clearAll(); Prefs.set("onboarded", true); build() } }
            }
            "About" -> {
                val pi = try { packageManager.getPackageInfo(packageName, 0) } catch (_: Exception) { null }
                group("PyCode")
                info("Version", (pi?.versionName ?: "?") + "  (build " + (pi?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0) + ")")
                info("Python", Python.getInstance().getModule("sys").get("version").toString().substringBefore(' '))
                info("Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                group("Help")
                link("Report a problem", "Send us an email with your device info") { Report.send(this) }
                group("Licenses")
                info("Open source", "PyCode: MIT. CodeMirror 6: MIT. Chaquopy: MIT (Python: PSF License). AndroidX, Material Components, Room: Apache 2.0. Poppins font: SIL Open Font License.")
            }
        }
    }

    private fun mainPage() {
        group("")
        sections.forEach { sc ->
            val cl = Color.parseColor(sc.hex)
            val tile = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor((cl and 0x00FFFFFF) or 0x26000000) } }
            tile.addView(ImageView(this).apply { setImageResource(sc.icon); setColorFilter(cl) }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(14, 12, 14, 12); isClickable = true; background = ripple() }
            r.addView(tile, lp(dp(42), dp(42)).apply { rightMargin = dp(14) })
            val col = linear(this); col.addView(label(this, sc.key, 16f).apply { setTypeface(typeface, Typeface.BOLD) }); col.addView(label(this, sc.desc, 12.5f, R.color.text_secondary))
            r.addView(col, lp(0, WRAP, 1f)); r.addView(label(this, "›", 22f, R.color.text_secondary))
            r.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java).putExtra("section", sc.key)) }
            addRow(r)
        }
    }

    // ---------------------------------------------------------------------------------------------- building blocks
    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0x2235D6A0), null, android.graphics.drawable.ColorDrawable(Color.WHITE))

    private fun group(title: String) {
        if (title.isNotEmpty()) box.addView(label(this, title.uppercase(), 12f, R.color.text_secondary).apply { setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.12f; pad(6, 18, 6, 8) })
        else box.addView(View(this), lp(MATCH, dp(8)))
        card = linear(this).apply { background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) } }
        box.addView(card)
    }

    private fun addRow(v: View) {
        val c = card ?: return
        if (c.childCount > 0) c.addView(View(this).apply { setBackgroundColor(color(R.color.border)) }, lp(MATCH, 1).apply { leftMargin = dp(16) })
        c.addView(v)
    }

    private fun line(t: String, sub: String, right: View?, click: (() -> Unit)?): View {
        val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(16, 13, 14, 13) }
        val col = linear(this); col.addView(label(this, t, 15f))
        if (sub.isNotEmpty()) col.addView(label(this, sub, 12.5f, R.color.text_secondary).apply { pad(0, 2, 0, 0) })
        r.addView(col, lp(0, WRAP, 1f))
        if (right != null) r.addView(right, lp(WRAP, WRAP).apply { leftMargin = dp(12) })
        if (click != null) { r.isClickable = true; r.background = ripple(); r.setOnClickListener { click() } }
        return r
    }

    private fun toggle(t: String, sub: String, key: String, def: Boolean) {
        val sw = Switch(this).apply { isChecked = Prefs.bool(key, def); setOnCheckedChangeListener { _, c -> Prefs.set(key, c) } }
        addRow(line(t, sub, sw) { sw.toggle() })
    }

    private fun stepper(t: String, sub: String, key: String, def: Int, min: Int, max: Int, step: Int, fmt: (Int) -> String, also: List<String> = emptyList()) {
        val value = label(this, fmt(Prefs.int(key, def)), 14f, R.color.accent).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); minWidth = dp(58) }
        fun btn(sym: String, d: Int) = TextView(this).apply {
            text = sym; textSize = 18f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(color(R.color.bg_editor)); setStroke(dp(1), color(R.color.border)) }
            setOnClickListener { val v = (Prefs.int(key, def) + d).coerceIn(min, max); Prefs.set(key, v); also.forEach { Prefs.set(it, v) }; value.text = fmt(v) }
        }
        val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; addView(btn("−", -step), lp(dp(36), dp(36))); addView(value); addView(btn("+", step), lp(dp(36), dp(36))) }
        addRow(line(t, sub, r, null))
    }

    /** Pick one value from a list; shows a readable label. */
    private fun choiceL(t: String, sub: String, key: String, def: String, opts: List<Pair<String, String>>) {
        val cur = opts.firstOrNull { it.second == Prefs.str(key, def) }?.first ?: opts.first().first
        val v = label(this, "$cur  ›", 14f, R.color.accent)
        addRow(line(t, sub, v) { Dialogs.choose(this, t, opts.map { it.first }) { i -> Prefs.set(key, opts[i].second); build() } })
    }

    private fun link(t: String, sub: String, click: () -> Unit) = addRow(line(t, sub, label(this, "›", 22f, R.color.text_secondary), click))
    private fun action(t: String, value: String, click: () -> Unit) = addRow(line(t, "", if (value.isEmpty()) label(this, "›", 22f, R.color.text_secondary) else label(this, value, 13f, R.color.text_secondary), click))
    private fun info(t: String, v: String) = addRow(line(t, v, null, null))

    private fun themeRow(name: String) {
        val c = Themes.colors(name)
        fun col(k: String) = Color.parseColor(c[k] as String)
        val prev = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(col("bg")); setStroke(dp(1), color(R.color.border)) } }
        val bars = linear(this).apply { pad(9, 8, 9, 8) }
        listOf("keyword" to 26, "func" to 36, "string" to 20).forEach { (k, w) -> bars.addView(View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3).toFloat(); setColor(col(k)) } }, lp(dp(w), dp(5)).apply { bottomMargin = dp(5) }) }
        prev.addView(bars)
        val selected = Themes.currentName() == name
        val mark = label(this, if (selected) "✓" else "", 18f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD) }
        val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(14, 12, 16, 12); isClickable = true; background = ripple() }
        r.addView(prev, lp(dp(64), dp(46)).apply { rightMargin = dp(14) })
        r.addView(label(this, name, 15f).apply { if (selected) setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        r.addView(mark)
        r.setOnClickListener { Prefs.set("theme", name); build() }
        addRow(r)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
