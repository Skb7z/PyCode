package dev.pycode.app

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.chaquo.python.Python
import dev.pycode.app.data.Prefs
import org.json.JSONObject
import java.io.File

/** Settings: every row reads/writes Prefs (Room), so everything persists. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var box: LinearLayout
    private var section: String? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        section = intent.getStringExtra("section")
        title = section ?: "Settings"
        val sv = ScrollView(this); box = linear(this); box.pad(0, 0, 0, 24); sv.addView(box); setContentView(sv)
        build()
    }

    private val sections = linkedMapOf(
        "Appearance" to "Theme, font size, colors", "Keyboard & Mouse" to "Shortcuts, external devices", "Editor" to "Autocomplete, indentation, brackets",
        "Terminal" to "Font, history, split view", "Python & Packages" to "Runtime, libraries", "Files & Storage" to "Autosave, backups, storage",
        "Run & Debug" to "Execution limits, debugger", "Privacy & Security" to "Local data, permissions", "About PyCode" to "Version, licenses")

    private fun build() {
        box.removeAllViews()
        val sec = section
        if (sec == null) { sections.forEach { (k, v) -> row(k, v) { startActivity(Intent(this, SettingsActivity::class.java).putExtra("section", k)) } }; return }
        when (sec) {
            "Appearance" -> {
                choice("Theme", "theme", Themes.names, "PyCode Dark")
                row("Customize 'Custom Theme' colors", "Edit editor, syntax, selection, cursor and line colors (#RRGGBB)") { customTheme() }
                choice("Editor font", "fontFamily", listOf("monospace", "'Droid Sans Mono', monospace", "'Courier New', monospace", "serif"), "monospace")
                number("Editor font size", "fontSize", 14, 6, 40); number("Line spacing (%)", "lineSpacing", 140, 100, 250)
                choice("Cursor appearance", "cursorStyle", listOf("line", "thick", "block"), "line")
                toggle("Word wrapping", "wrap", false)
                choice("UI density", "density", listOf("comfortable", "compact"), "comfortable")
            }
            "Keyboard & Mouse" -> {
                toggle("Enable hardware keyboard shortcuts", "hwShortcuts", true)
                row("Keyboard shortcuts", "View, search, change, restore defaults") { startActivity(Intent(this, ShortcutsActivity::class.java)) }
                info("External keyboard", if (android.view.InputDevice.getDeviceIds().any { id -> android.view.InputDevice.getDevice(id)?.let { !it.isVirtual && it.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC } == true }) "Detected" else "Not detected")
                toggle("Right-click context menu (mouse)", "contextMenu", true)
                toggle("Show on-screen extra keys bar", "extraKeys", true)
            }
            "Editor" -> {
                toggle("Autocomplete", "autocomplete", true); number("Suggestion font size", "acFontSize", 14, 8, 28); number("Suggestion rows", "acRows", 8, 3, 15)
                toggle("Auto indentation", "autoIndent", true); toggle("Auto close brackets", "autoBrackets", true); toggle("Auto close quotes", "autoQuotes", true)
                toggle("Code folding", "folding", true); toggle("Line numbers", "lineNumbers", true); toggle("Indentation guides", "guides", true)
                toggle("Highlight current line", "activeLine", true); number("Tab size", "tabSize", 4, 1, 8); number("Indent width", "indentWidth", 4, 1, 8)
                toggle("Format on save (.py, safe formatter)", "formatOnSave", false)
            }
            "Terminal" -> {
                number("Terminal font size", "termFontSize", 12, 8, 28); number("Output history (lines)", "termHistory", 5000, 200, 100000)
                toggle("Split View by default", "splitDefault", false); number("Split ratio: editor % ", "splitRatio", 60, 15, 85)
                toggle("Clear terminal before each run", "clearOnRun", true)
            }
            "Python & Packages" -> {
                val pi = try { JSONObject(Python.getInstance().getModule("pycode_runner").callAttr("python_info").toString()) } catch (_: Throwable) { JSONObject() }
                info("Python version", pi.optString("version")); info("Runtime", pi.optString("impl") + " on " + pi.optString("machine") + " (Chaquopy)")
                info("Device ABI", Pkg.abi); info("Installed package storage", fmtBytes(Pkg.storage()))
                row("Package Manager", "Install, update, uninstall packages") { startActivity(Intent(this, PackagesActivity::class.java)) }
            }
            "Files & Storage" -> {
                toggle("Auto Save", "autosave", true); number("Auto Save delay (ms)", "autosaveDelay", 1500, 300, 30000)
                toggle("Backup before overwrite/delete", "backupOnOverwrite", true)
                val ws = Workspace(this)
                info("Default project folder", ws.projectsDir.absolutePath); info("Storage used by PyCode", fmtBytes(dirSize(filesDir)))
                row("Clear recent files", "") { Prefs.db().recent().clear(); toast("Cleared") }
                row("Backups (${ws.backupDir.list()?.size ?: 0})", "Tap to delete all backups") { Dialogs.confirm(this, "Delete all backups?", "This cannot be undone.", "Delete") { ws.backupDir.listFiles()?.forEach { it.deleteRecursively() }; build() } }
            }
            "Run & Debug" -> {
                choice("Working directory", "cwdMode", listOf("file", "project"), "file")
                number("Execution time limit (seconds, 0 = none)", "timeLimit", 0, 0, 86400); number("Output limit (KB)", "outLimitKb", 2048, 16, 102400)
                toggle("Debugger: stop on first line", "debugStopOnEntry", false); toggle("Remember breakpoints", "rememberBps", true)
                info("Debug mode", "Use 'Run with Debugging' (Ctrl+Shift+R). Ordinary Run does not trace lines.")
            }
            "Privacy & Security" -> {
                info("Your data", "Projects, settings and backups stay on this device. No account, no analytics, no uploads.")
                info("Network", "PyCode itself uses the network only for the Package Manager when you tap a button. Python programs you run may use it.")
                info("Permissions", "Only INTERNET. Files outside PyCode are accessed through the Android file picker.")
                info("Security warning", "Running Python code is NOT sandboxed beyond Android's app sandbox. Only run code you trust.")
                row("Clear application cache", "") { cacheDir.deleteRecursively(); toast("Cache cleared") }
                row("Reset all settings", "Keeps your files") { Dialogs.confirm(this, "Reset settings?", "Onboarding will not be shown again.", "Reset") { Prefs.clearAll(); Prefs.set("onboarded", true); build() } }
            }
            "About PyCode" -> {
                info("App version", "1.0.0"); info("Python version", Python.getInstance().getModule("sys").get("version").toString().substringBefore(' '))
                info("Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                info("Open-source licenses", "PyCode: MIT. CodeMirror 6: MIT. Chaquopy: MIT (Python: PSF License). AndroidX / Material Components / Room: Apache 2.0.")
                info("Credits", "Editor by CodeMirror; Python runtime by Chaquopy."); info("Repository", "Set your GitHub URL in README.md after you upload the project.")
            }
        }
    }

    private fun header(t: String, sub: String): LinearLayout = linear(this).apply {
        pad(16, 12, 16, 12); addView(label(context, t, 15f)); if (sub.isNotEmpty()) addView(label(context, sub, 12f, R.color.text_secondary))
    }
    private fun row(t: String, sub: String, click: () -> Unit) { box.addView(header(t, sub).apply { setOnClickListener { click() } }) }
    private fun info(t: String, v: String) { box.addView(header(t, v)) }
    private fun toggle(t: String, key: String, def: Boolean) {
        val r = linear(this, false).apply { pad(16, 8, 16, 8); gravity = android.view.Gravity.CENTER_VERTICAL }
        r.addView(label(this, t, 15f), lp(0, WRAP, 1f))
        r.addView(Switch(this).apply { isChecked = Prefs.bool(key, def); setOnCheckedChangeListener { _, c -> Prefs.set(key, c) } })
        box.addView(r)
    }
    private fun choice(t: String, key: String, opts: List<String>, def: String) {
        val h = header(t, Prefs.str(key, def))
        h.setOnClickListener { Dialogs.choose(this, t, opts) { i -> Prefs.set(key, opts[i]); build() } }
        box.addView(h)
    }
    private fun number(t: String, key: String, def: Int, min: Int, max: Int) {
        val h = header(t, Prefs.int(key, def).toString())
        h.setOnClickListener {
            Dialogs.prompt(this, t, Prefs.int(key, def).toString(), "$min - $max") { s -> val v = s.toIntOrNull(); if (v == null || v < min || v > max) toast("Enter a number between $min and $max") else { Prefs.set(key, v); build() } }
        }
        box.addView(h)
    }
    private fun customTheme() {
        val col = linear(this).apply { pad(16, 8, 16, 0) }; val fields = HashMap<String, EditText>()
        for (f in Themes.fields) {
            col.addView(label(this, f, 12f, R.color.text_secondary))
            val et = EditText(this).apply { setSingleLine(); setText(Prefs.str("ct.$f", Themes.customDefault(f))) }; fields[f] = et; col.addView(et)
        }
        AlertDialog.Builder(this).setTitle("Custom Theme (#RRGGBB)").setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Save & use") { _, _ ->
                for ((f, et) in fields) { val v = et.text.toString().trim(); if (v.matches(Regex("#[0-9A-Fa-f]{6}"))) Prefs.set("ct.$f", v) }
                Prefs.set("theme", "Custom Theme"); build()
            }.setNegativeButton("Cancel", null).show()
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
