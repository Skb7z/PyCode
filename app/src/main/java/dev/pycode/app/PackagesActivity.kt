package dev.pycode.app

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.util.concurrent.Executors

class PackagesActivity : AppCompatActivity() {
    private class RowViews(val sub: TextView, val btn: TextView) { var binder: () -> Unit = {} }

    companion object {
        // Install state lives here (not in the activity) so installs keep running while you leave / rotate the screen.
        private val main = Handler(Looper.getMainLooper())
        val progress = HashMap<String, Int>()      // name -> percent; present = currently installing
        val status = HashMap<String, String>()     // name -> latest log line
        val failure = HashMap<String, String>()    // name -> error message of the last failed install
        var current: PackagesActivity? = null

        fun startInstall(name: String) {
            if (name in progress) return
            failure.remove(name); progress[name] = 0; status[name] = "Starting…"
            current?.refreshRow(name)
            Thread {
                val cb = PkgCallback(
                    { s -> main.post { status[name] = s.trim().lineSequence().firstOrNull().orEmpty(); current?.refreshRow(name) } },
                    { p -> main.post { progress[name] = p.coerceIn(0, 100); current?.refreshRow(name) } })
                val res = try { Pkg.install(name, cb) } catch (t: Throwable) { JSONObject().put("ok", false).put("message", t.message ?: t.toString()) }
                main.post {
                    progress.remove(name); status.remove(name)
                    val ok = res.optBoolean("ok")
                    if (!ok) failure[name] = res.optString("message", "Failed")
                    current?.onInstallDone(name, ok, res.optString("message"))
                }
            }.start()
        }
    }

    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private val tabViews = HashMap<String, Pair<TextView, View>>()
    private var tab = "all"
    private val updates = ArrayList<JSONObject>()
    private val infoCache = HashMap<String, JSONObject>()
    private val failed = HashSet<String>()
    private val pending = HashSet<String>()
    private val installed = HashMap<String, String>()      // normalized name -> installed version
    private val rows = HashMap<String, RowViews>()
    private val extra = ArrayList<String>()                // names typed in the search box that are not in the catalog
    private val pool = Executors.newFixedThreadPool(3)

    private fun norm(n: String) = n.lowercase().replace('_', '-').replace('.', '-')

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); title = "Python Packages"; current = this
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }

        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(4, 0, 16, 0) }
        bar.addView(TextView(this).apply { text = "←"; textSize = 24f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true; setOnClickListener { finish() } }, lp(dp(52), dp(52)))
        bar.addView(label(this, "Python Packages", 19f).apply { setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        root.addView(bar, lp(MATCH, dp(52)))

        search = EditText(this).apply {
            hint = "Search packages…"; setHintTextColor(color(R.color.text_secondary)); setTextColor(color(R.color.text)); textSize = 15f
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH; pad(16, 12, 16, 12)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0); compoundDrawablePadding = dp(10)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { if (tab != "updates") render() }
            })
            setOnEditorActionListener { _, _, _ -> addFromSearch(); true }
        }
        root.addView(search, lp(MATCH, WRAP).apply { setMargins(dp(16), dp(6), dp(16), dp(8)) })

        val tabRow = linear(this, false)
        for ((k, t) in listOf("all" to "All", "installed" to "Installed", "updates" to "Updates")) {
            val tv = label(this, t, 15f).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); pad(0, 12, 0, 12) }
            val ind = View(this)
            tabViews[k] = tv to ind
            tabRow.addView(linear(this).apply { addView(tv, lp(MATCH, WRAP)); addView(ind, lp(MATCH, dp(2))); setOnClickListener { setTab(k) } }, lp(0, WRAP, 1f))
        }
        root.addView(tabRow, lp(MATCH, WRAP))
        root.addView(View(this).apply { setBackgroundColor(color(R.color.border)) }, lp(MATCH, 1))

        list = linear(this).apply { pad(0, 4, 0, 12) }
        root.addView(ScrollView(this).apply { addView(list) }, lp(MATCH, 0, 1f))

        root.addView(label(this, "ⓘ   Compatible with Android (${Pkg.abi}). Every install is import-tested.", 12f, R.color.text_secondary).apply {
            pad(16, 12, 16, 12)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(color(R.color.bg_secondary)) }
        }, lp(MATCH, WRAP).apply { setMargins(dp(16), dp(6), dp(16), dp(12)) })

        setContentView(root)
        styleTabs(); refreshInstalled(); render()
    }

    override fun onDestroy() { if (current === this) current = null; pool.shutdownNow(); super.onDestroy() }

    // ----------------------------------------------------------------------------------------- helpers
    private fun styleTabs() = tabViews.forEach { (k, v) ->
        v.first.setTextColor(color(if (k == tab) R.color.accent else R.color.text_secondary))
        v.second.setBackgroundColor(if (k == tab) color(R.color.accent) else Color.TRANSPARENT)
    }

    private fun setTab(k: String) { tab = k; styleTabs(); if (k == "updates") checkUpdates() else render() }

    private fun refreshInstalled() = Thread {
        val m = HashMap<String, String>()
        try { val a = Pkg.installed(); for (i in 0 until a.length()) { val o = a.getJSONObject(i); m[norm(o.getString("name"))] = o.getString("version") } } catch (_: Throwable) {}
        runOnUiThread { installed.clear(); installed.putAll(m); if (tab == "installed") render() else rows.keys.toList().forEach { refreshRow(it) } }
    }.start()

    fun refreshRow(name: String) { rows[name]?.binder?.invoke() }

    fun onInstallDone(name: String, ok: Boolean, msg: String) {
        if (isFinishing) return
        toast(if (ok) "✓ $name installed" else "✗ $name failed")
        if (ok) updates.removeAll { it.getString("name") == name }
        refreshInstalled()
        if (tab == "updates") render() else refreshRow(name)
    }

    private fun pkgIcon(name: String): View {
        val id = resources.getIdentifier("ic_pkg_" + norm(name).replace('-', '_'), "drawable", packageName).let { if (it == 0) R.drawable.ic_pkg_default else it }
        return ImageView(this).apply {
            setImageResource(id); scaleType = ImageView.ScaleType.FIT_CENTER; pad(11, 11, 11, 11)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#161B22")); setStroke(dp(1), color(R.color.border)) }
        }
    }

    private fun pill(tv: TextView, text: String, fg: Int, filled: Boolean, onClick: (() -> Unit)?) {
        tv.text = text; tv.setTextColor(fg)
        tv.background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(if (filled) (fg and 0x00FFFFFF) or 0x26000000 else Color.TRANSPARENT); setStroke(dp(1), fg) }
        tv.alpha = if (onClick != null) 1f else 0.6f
        tv.isClickable = onClick != null
        tv.setOnClickListener(if (onClick != null) View.OnClickListener { onClick() } else null)
    }

    /** Pill that fills from the left as the install progresses ("42%"). */
    private fun progressPill(tv: TextView, percent: Int) {
        val fg = color(R.color.accent); val r = dp(22).toFloat()
        val outline = GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT); setStroke(dp(1), fg) }
        val fill = ClipDrawable(GradientDrawable().apply { cornerRadius = r; setColor((fg and 0x00FFFFFF) or 0x55000000) }, Gravity.START, ClipDrawable.HORIZONTAL)
        fill.level = percent * 100
        tv.background = LayerDrawable(arrayOf(outline, fill))
        tv.text = "$percent%"; tv.setTextColor(fg); tv.alpha = 1f; tv.isClickable = false; tv.setOnClickListener(null)
    }

    /** Shows installing progress / failure for [name] if there is any. Returns true when it handled the row. */
    private fun busy(name: String, rv: RowViews, retry: () -> Unit): Boolean {
        val p = progress[name]
        if (p != null) { progressPill(rv.btn, p); rv.sub.text = status[name] ?: "Installing…"; rv.sub.setTextColor(color(R.color.accent)); rv.sub.setOnClickListener(null); return true }
        val err = failure[name]
        if (err != null) {
            pill(rv.btn, "Retry", color(R.color.error), false) { failure.remove(name); retry() }
            rv.sub.text = "Failed — tap for details"; rv.sub.setTextColor(color(R.color.error))
            rv.sub.setOnClickListener { Dialogs.message(this, name, err) }
            return true
        }
        rv.sub.setTextColor(color(R.color.text_secondary)); rv.sub.setOnClickListener(null)
        return false
    }

    private fun card(name: String, summary: String, sub: String, onTap: () -> Unit): Pair<View, RowViews> {
        val wrap = linear(this)
        val row = linear(this, false).apply { pad(16, 12, 16, 12); gravity = Gravity.CENTER_VERTICAL; setOnClickListener { onTap() } }
        row.addView(pkgIcon(name), lp(dp(50), dp(50)))
        val col = linear(this).apply { pad(14, 0, 10, 0) }
        col.addView(label(this, name, 16f).apply { setTypeface(typeface, Typeface.BOLD) })
        if (summary.isNotEmpty()) col.addView(label(this, summary, 13f, R.color.text_secondary).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val subTv = label(this, sub, 12f, R.color.text_secondary).apply { pad(0, 2, 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        col.addView(subTv)
        row.addView(col, lp(0, WRAP, 1f))
        val btn = TextView(this).apply { textSize = 13f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER; pad(14, 8, 14, 8); minWidth = dp(92) }
        row.addView(btn, lp(WRAP, WRAP))
        wrap.addView(row); wrap.addView(View(this).apply { setBackgroundColor((color(R.color.border) and 0x00FFFFFF) or 0x66000000) }, lp(MATCH, 1).apply { leftMargin = dp(80) })
        return wrap to RowViews(subTv, btn)
    }

    // ----------------------------------------------------------------------------------------- rendering
    private fun render() {
        list.removeAllViews(); rows.clear()
        val q = search.text.toString().trim().lowercase()
        when (tab) {
            "installed" -> renderInstalled(q)
            "updates" -> renderUpdates()
            else -> {
                val items = Pkg.catalog + extra.filter { e -> Pkg.catalog.none { it.first == e } }.map { it to "Package from PyPI" }
                val shown = items.filter { q.isEmpty() || it.first.lowercase().contains(q) || it.second.lowercase().contains(q) }
                if (shown.isEmpty()) list.addView(label(this, "No package matches “$q”.\nPress search on the keyboard to look it up on PyPI.", 13f, R.color.text_secondary).apply { pad(20, 24, 20, 24) })
                shown.forEach { (n, d) ->
                    val (v, rv) = card(n, d, "") { details(n) }
                    rv.binder = { bind(n) }
                    rows[n] = rv; list.addView(v); bind(n); load(n)
                }
            }
        }
    }

    private fun renderInstalled(q: String) = Thread {
        val inst = try { Pkg.installed() } catch (_: Throwable) { org.json.JSONArray() }
        runOnUiThread {
            if (tab != "installed") return@runOnUiThread
            list.removeAllViews(); rows.clear()
            var n = 0
            for (i in 0 until inst.length()) {
                val o = inst.getJSONObject(i); val name = o.getString("name"); val user = o.getBoolean("user")
                if (q.isNotEmpty() && !name.lowercase().contains(q)) continue
                n++
                val (v, rv) = card(name, "", "v${o.getString("version")} • ${if (user) "installed by you" else "bundled with the app"}") { details(name) }
                val subText = "v${o.getString("version")} • ${if (user) "installed by you" else "bundled with the app"}"
                rv.binder = {
                    if (!busy(name, rv) { PackagesActivity.startInstall(name) }) {
                        rv.sub.text = subText
                        if (user) pill(rv.btn, "Uninstall", color(R.color.error), false) {
                            Dialogs.confirm(this, "Uninstall $name?", "", "Uninstall") { Thread { val r = Pkg.uninstall(name); runOnUiThread { toast(r.getString("message")); refreshInstalled(); render() } }.start() }
                        } else pill(rv.btn, "✓ Bundled", color(R.color.text_secondary), false, null)
                    }
                }
                rows[name] = rv; rv.binder(); list.addView(v)
            }
            if (n == 0) list.addView(label(this, "Nothing installed yet.", 13f, R.color.text_secondary).apply { pad(20, 24, 20, 24) })
        }
    }.start()

    private fun renderUpdates() {
        if (updates.isEmpty()) list.addView(label(this, "No updates found.\nTap the Updates tab again to check (uses the network).", 13f, R.color.text_secondary).apply { pad(20, 24, 20, 24) })
        updates.forEach { u ->
            val name = u.getString("name")
            val subText = "v${u.getString("installed")}  →  v${u.getString("latest")}"
            val (v, rv) = card(name, "", subText) { details(name) }
            rv.binder = {
                if (!busy(name, rv) { PackagesActivity.startInstall(name) }) { rv.sub.text = subText; pill(rv.btn, "Update", color(R.color.accent), true) { PackagesActivity.startInstall(name) } }
            }
            rows[name] = rv; rv.binder(); list.addView(v)
        }
    }

    /** Fills in the version/size line and the button of one catalog row from what we know so far. */
    private fun bind(name: String) {
        val rv = rows[name] ?: return
        if (busy(name, rv) { PackagesActivity.startInstall(name) }) return
        val info = infoCache[name]; val inst = installed[norm(name)]
        val accent = color(R.color.accent); val grey = color(R.color.text_secondary)
        val compat = info?.getString("compat") ?: ""
        rv.sub.text = when {
            inst != null -> "v$inst • installed"
            info == null -> if (name in failed) "Could not check (offline?) • tap Retry" else "Checking…"
            !info.getBoolean("exists") -> "Not found on PyPI"
            compat == "none" -> "No Android build for this Python version yet"
            else -> "v${info.getString("version")}" + (if (info.getLong("size") > 0) " • ${fmtBytes(info.getLong("size"))}" else "")
        }
        when {
            inst != null -> pill(rv.btn, "✓ Installed", accent, true) { details(name) }
            info == null && name in failed -> pill(rv.btn, "Retry", grey, false) { failed.remove(name); bind(name); load(name) }
            info == null -> pill(rv.btn, "…", grey, false, null)
            !info.getBoolean("exists") || compat == "none" -> pill(rv.btn, "Unavailable", grey, false, null)
            else -> pill(rv.btn, "Install", accent, false) { PackagesActivity.startInstall(name) }
        }
    }

    private fun load(name: String) {
        if (name in infoCache || name in pending) return
        pending.add(name)
        pool.execute {
            val r = try { Pkg.info(name) } catch (_: Throwable) { null }
            runOnUiThread {
                pending.remove(name)
                if (r != null) infoCache[name] = r else failed.add(name)
                refreshRow(name)
            }
        }
    }

    private fun addFromSearch() {
        val q = search.text.toString().trim(); if (q.isEmpty()) return
        if (Pkg.catalog.none { it.first.equals(q, true) } && extra.none { it.equals(q, true) }) extra.add(q)
        tab = "all"; styleTabs(); search.setText(q); render()
    }

    private fun checkUpdates() { updates.clear(); Dialogs.runWithLog(this, "Checking for updates (network)", { cb ->
        val a = Pkg.updates(cb); for (i in 0 until a.length()) updates.add(a.getJSONObject(i)); "${updates.size} update(s) available" }) { render() } }

    private fun details(name: String) {
        toast("Checking $name…")
        Thread {
            val i = try { Pkg.info(name) } catch (e: Throwable) { runOnUiThread { Dialogs.message(this, name, "Could not check (offline?): ${e.message}") }; return@Thread }
            infoCache[name] = i
            runOnUiThread {
                val compat = i.getString("compat")
                val status = when { !i.getBoolean("exists") -> "Not found on PyPI"; compat == "pure" -> "✓ Compatible (pure Python wheel)"; compat == "android" -> "✓ Compatible (native Android wheel, ${i.getString("source")})"; else -> "✗ No Android build exists for this Python version yet" }
                val sb = StringBuilder().append(i.getString("summary")).append("\n\n").append(status).append("\n")
                if (compat != "none") sb.append("Version to install: ${i.getString("version")}").append(if (i.getLong("size") > 0) "  (${fmtBytes(i.getLong("size"))})" else "").append("\n")
                if (i.getString("latest").isNotEmpty()) sb.append("Latest release: ${i.getString("latest")}\n")
                if (i.getString("installed").isNotEmpty()) sb.append("Installed: ${i.getString("installed")}\n")
                if (i.getString("reason").isNotEmpty()) sb.append("\n").append(i.getString("reason")).append("\n")
                val b = AlertDialog.Builder(this).setTitle(i.getString("name")).setMessage(sb.toString()).setNegativeButton("Close", null)
                if (compat != "none") b.setPositiveButton(if (i.getString("installed").isNotEmpty()) "Reinstall / update" else "Install") { _, _ -> PackagesActivity.startInstall(name) }
                b.show()
                refreshRow(name)
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
