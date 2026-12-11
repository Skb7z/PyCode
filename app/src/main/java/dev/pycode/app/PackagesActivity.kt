package dev.pycode.app

import android.app.AlertDialog
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class PackagesActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var tab = "all"
    private val updates = ArrayList<JSONObject>()
    private val infoCache = HashMap<String, JSONObject>()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); title = "Python Packages"
        val root = linear(this)
        search = EditText(this).apply { hint = "Search PyPI by exact package name…"; setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, _, _ -> doSearch(); true } }
        root.addView(search, lp(MATCH, WRAP))
        val tabs = linear(this, false)
        for ((k, t) in listOf("all" to "All", "installed" to "Installed", "updates" to "Updates"))
            tabs.addView(Button(this).apply { text = t; setOnClickListener { tab = k; if (k == "updates") checkUpdates() else render() } }, lp(0, WRAP, 1f))
        root.addView(tabs, lp(MATCH, WRAP))
        list = linear(this); root.addView(ScrollView(this).apply { addView(list) }, lp(MATCH, 0, 1f))
        root.addView(label(this, "Compatible with: ${Pkg.abi}. Only wheels that really work on this device are installed; each install is import-tested.", 11f, R.color.text_secondary).apply { pad(10, 6, 10, 6) })
        setContentView(root); render()
    }

    private fun row(name: String, sub: String, btn: String?, onBtn: (() -> Unit)?, onTap: () -> Unit): LinearLayout = linear(this, false).apply {
        pad(14, 10, 14, 10); gravity = android.view.Gravity.CENTER_VERTICAL; setOnClickListener { onTap() }
        val c = linear(context); c.addView(label(context, name, 16f)); c.addView(label(context, sub, 12f, R.color.text_secondary)); addView(c, lp(0, WRAP, 1f))
        if (btn != null) addView(Button(context).apply { text = btn; setOnClickListener { onBtn?.invoke() } })
    }

    private fun render() {
        list.removeAllViews()
        when (tab) {
            "installed" -> Thread {
                val inst = Pkg.installed()
                runOnUiThread { list.removeAllViews(); for (i in 0 until inst.length()) { val o = inst.getJSONObject(i); val n = o.getString("name")
                    list.addView(row(n, "v${o.getString("version")} • ${if (o.getBoolean("user")) "installed by you" else "bundled with app"}", if (o.getBoolean("user")) "Uninstall" else null,
                        { Dialogs.confirm(this, "Uninstall $n?", "", "Uninstall") { Thread { val r = Pkg.uninstall(n); runOnUiThread { toast(r.getString("message")); render() } }.start() } }) { details(n) }) } }
            }.start()
            "updates" -> { if (updates.isEmpty()) list.addView(label(this, "No updates found (tap Updates to check again).", 13f, R.color.text_secondary).apply { pad(14, 14, 14, 14) })
                updates.forEach { u -> list.addView(row(u.getString("name"), "${u.getString("installed")} → ${u.getString("latest")}", "Update", { install(u.getString("name")) }) { details(u.getString("name")) }) } }
            else -> Pkg.catalog.forEach { (n, d) -> list.addView(row(n, d, "Check", { details(n) }) { details(n) }) }
        }
    }

    private fun checkUpdates() { tab = "updates"; updates.clear(); Dialogs.runWithLog(this, "Checking for updates (network)", { cb ->
        val a = Pkg.updates(cb); for (i in 0 until a.length()) updates.add(a.getJSONObject(i)); "${updates.size} update(s) available" }) { render() } }

    private fun doSearch() {
        val q = search.text.toString().trim(); if (q.isEmpty()) return
        details(q)
    }

    private fun details(name: String) {
        toast("Checking $name…")
        Thread {
            val i = try { Pkg.info(name) } catch (e: Throwable) { runOnUiThread { Dialogs.message(this, name, "Could not check (offline?): ${e.message}") }; return@Thread }
            infoCache[name] = i
            runOnUiThread {
                val compat = i.getString("compat")
                val status = when { !i.getBoolean("exists") -> "Not found on PyPI"; compat == "pure" -> "✓ Compatible (pure Python wheel)"; compat == "android" -> "✓ Compatible (native Android wheel, ${i.getString("source")})"; else -> "✗ Not compatible" }
                val sb = StringBuilder().append(i.getString("summary")).append("\n\n").append(status).append("\n")
                if (compat != "none") sb.append("Version to install: ${i.getString("version")}").append(if (i.getLong("size") > 0) "  (${fmtBytes(i.getLong("size"))})" else "").append("\n")
                if (i.getString("latest").isNotEmpty()) sb.append("Latest release: ${i.getString("latest")}\n")
                if (i.getString("installed").isNotEmpty()) sb.append("Installed: ${i.getString("installed")}\n")
                if (i.getString("reason").isNotEmpty()) sb.append("\n").append(i.getString("reason")).append("\n")
                val b = AlertDialog.Builder(this).setTitle(i.getString("name")).setMessage(sb.toString()).setNegativeButton("Close", null)
                if (compat != "none") b.setPositiveButton(if (i.getString("installed").isNotEmpty()) "Reinstall / update" else "Install") { _, _ -> install(name) }
                b.show()
            }
        }.start()
    }

    private fun install(name: String) = Dialogs.runWithLog(this, "Installing $name", { cb ->
        val r = Pkg.install(name, cb); (if (r.getBoolean("ok")) "SUCCESS: " else "FAILED: ") + r.getString("message")
    }) { render() }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
