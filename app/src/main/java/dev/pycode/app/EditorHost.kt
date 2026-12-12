package dev.pycode.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.chaquo.python.Python
import dev.pycode.app.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream

/** Wraps the CodeMirror 6 WebView and the (only) Kotlin <-> JavaScript bridge. Content is served from local assets only. */
@SuppressLint("SetJavaScriptEnabled")
class EditorHost(private val activity: Activity, val web: WebView, private val cb: Callbacks) {
    interface Callbacks {
        fun onReady(); fun onDirty(id: String, dirty: Boolean); fun onIdle(id: String)
        fun onCursor(id: String, line: Int, col: Int); fun onBreakpoints(id: String, lines: List<Int>); fun onEscape()
    }

    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private val pending = ArrayList<() -> Unit>()
    private val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(activity)).build()

    init {
        web.settings.apply {
            javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false
            setSupportZoom(false); builtInZoomControls = false
        }
        web.setBackgroundColor(Color.parseColor("#0D1117"))
        web.isFocusable = true; web.isFocusableInTouchMode = true
        web.addJavascriptInterface(Bridge(), "AndroidBridge")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.host != WebViewAssetLoader.DEFAULT_DOMAIN) // block everything that is not the local editor
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                return loader.shouldInterceptRequest(request.url)
            }
        }
        web.loadUrl("https://appassets.androidplatform.net/assets/editor/editor.html")
    }

    private fun whenReady(r: () -> Unit) { if (ready) r() else pending.add(r) }
    fun js(code: String) = whenReady { web.evaluateJavascript(code, null) }
    fun jsResult(code: String, onResult: (String?) -> Unit) = whenReady {
        web.evaluateJavascript(code) { raw ->
            val v = try { JSONTokener(raw ?: "null").nextValue() } catch (_: Exception) { null }
            onResult(if (v == null || v == JSONObject.NULL) null else v.toString())
        }
    }
    private fun q(s: String) = JSONObject.quote(s)

    fun applyTheme() = js("PyCode.setTheme(${Themes.json()})")
    fun applyConfig() {
        val c = JSONObject()
        c.put("fontSize", Prefs.int("fontSize", 14)); c.put("lineSpacing", Prefs.int("lineSpacing", 140) / 100.0)
        c.put("fontFamily", Prefs.str("fontFamily", "monospace")); c.put("acFontSize", Prefs.int("acFontSize", 14)); c.put("acRows", Prefs.int("acRows", 8))
        c.put("cursorStyle", Prefs.str("cursorStyle", "line")); c.put("lineNumbers", Prefs.bool("lineNumbers", true)); c.put("folding", Prefs.bool("folding", true))
        c.put("wrap", Prefs.bool("wrap", false)); c.put("autocomplete", Prefs.bool("autocomplete", true)); c.put("autoBrackets", Prefs.bool("autoBrackets", true))
        c.put("autoQuotes", Prefs.bool("autoQuotes", true)); c.put("autoIndent", Prefs.bool("autoIndent", true)); c.put("guides", Prefs.bool("guides", true))
        c.put("tabSize", Prefs.int("tabSize", 4)); c.put("indentWidth", Prefs.int("indentWidth", 4)); c.put("activeLine", Prefs.bool("activeLine", true))
        c.put("autosaveDelay", Prefs.int("autosaveDelay", 1500)); c.put("contextMenu", Prefs.bool("contextMenu", true))
        js("PyCode.setConfig($c)")
    }
    fun openTab(id: String, text: String, line: Int, col: Int, large: Boolean, bps: List<Int>) {
        val o = JSONObject().put("line", line).put("col", col).put("large", large).put("breakpoints", JSONArray(bps))
        js("PyCode.openTab(${q(id)}, ${q(text)}, $o)")
    }
    fun switchTab(id: String) = js("PyCode.switchTab(${q(id)})")
    fun closeTab(id: String) = js("PyCode.closeTab(${q(id)})")
    fun getText(id: String, r: (String) -> Unit) = jsResult("PyCode.getText(${q(id)})") { r(it ?: "") }
    fun setText(id: String, text: String) = js("PyCode.setText(${q(id)}, ${q(text)})")
    fun markClean(id: String) = js("PyCode.markClean(${q(id)})")
    fun setReadOnly(v: Boolean) = js("PyCode.setReadOnly($v)")
    fun setExecLine(n: Int) = js("PyCode.setExecLine($n)")
    fun setErrorLine(n: Int) = js("PyCode.setErrorLine($n)")
    fun clearMarks() = js("PyCode.clearMarks()")
    fun gotoLine(n: Int, col: Int = 1) = js("PyCode.gotoLine($n, $col)")
    fun cmd(name: String) = js("PyCode.cmd(${q(name)})")
    fun insert(text: String) = js("PyCode.insert(${q(text)})")
    fun selection(r: (String) -> Unit) = jsResult("PyCode.getSelection()") { r(it ?: "") }
    fun breakpoints(r: (List<Int>) -> Unit) = jsResult("PyCode.breakpoints()") { s ->
        r(try { val a = JSONArray(s ?: "[]"); (0 until a.length()).map { a.getInt(it) } } catch (_: Exception) { emptyList() })
    }
    fun focus() = js("PyCode.focus()")

    inner class Bridge {
        private fun clip() = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        @JavascriptInterface fun onReady() = main.post { ready = true; pending.forEach { it() }; pending.clear(); cb.onReady() }
        @JavascriptInterface fun onDirty(id: String, d: Boolean) { main.post { cb.onDirty(id, d) } }
        @JavascriptInterface fun onIdle(id: String) { main.post { cb.onIdle(id) } }
        @JavascriptInterface fun onCursor(id: String, line: Int, col: Int) { main.post { cb.onCursor(id, line, col) } }
        @JavascriptInterface fun onEscape() { main.post { cb.onEscape() } }
        @JavascriptInterface fun disableAutocomplete() {
            Prefs.set("autocomplete", false)
            main.post { android.widget.Toast.makeText(activity, "Suggestions turned off. Turn them on again in Settings → Editor.", android.widget.Toast.LENGTH_LONG).show() }
        }
        @JavascriptInterface fun onBreakpoints(id: String, json: String) {
            val l = try { val a = JSONArray(json); (0 until a.length()).map { a.getInt(it) } } catch (_: Exception) { emptyList() }
            main.post { cb.onBreakpoints(id, l) }
        }
        @JavascriptInterface fun clipSet(s: String) { main.post { clip().setPrimaryClip(ClipData.newPlainText("PyCode", s)) } }
        @JavascriptInterface fun clipGet(): String = try { clip().primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString() ?: "" } catch (_: Exception) { "" }
        @JavascriptInterface fun members(mod: String): String = try { Python.getInstance().getModule("pycode_runner").callAttr("module_members", mod).toString() } catch (_: Throwable) { "[]" }
        @JavascriptInterface fun modules(): String = try { Python.getInstance().getModule("pycode_runner").callAttr("module_names").toString() } catch (_: Throwable) { "[]" }
    }
}
