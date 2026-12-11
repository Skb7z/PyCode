package dev.pycode.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Bundle
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.GravityCompat
import androidx.documentfile.provider.DocumentFile
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chaquo.python.Python
import com.google.android.material.appbar.MaterialToolbar
import dev.pycode.app.data.Prefs
import dev.pycode.app.data.RecentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Tab(val id: String, var name: String, var file: File?, var uri: Uri?) {
    var dirty = false; var stamp = 0L; var large = false; var line = 1; var col = 1; var conflict = false
    var bps: List<Int> = emptyList()
    val key: String get() = file?.absolutePath ?: uri?.toString() ?: id
}

class MainActivity : AppCompatActivity(), EditorHost.Callbacks, ExecController.Listener, InputManager.InputDeviceListener {
    private companion object {
        const val M_NEW = 1; const val M_OPEN = 2; const val M_PROJECT = 3; const val M_RUN = 4; const val M_SAVE = 5; const val M_SAVEAS = 6
        const val M_SPLIT = 7; const val M_TERM = 8; const val M_DEBUG = 9; const val M_FIND = 10; const val M_REPLACE = 11; const val M_GOTO = 12
        const val M_FORMAT = 13; const val M_PALETTE = 14; const val M_PKGS = 15; const val M_SETTINGS = 16; const val M_RECENT = 17
        const val M_ENTRY = 18; const val M_EXPORT_FILE = 19; const val M_SHORTCUTS = 20; const val M_FOLD = 21
    }

    private lateinit var ws: Workspace
    private lateinit var editor: EditorHost
    private lateinit var exec: ExecController
    private val tabs = ArrayList<Tab>()
    private var current: Tab? = null
    private val closedStack = ArrayList<String>()
    private var curProject = ""
    private val lastBackup = HashMap<String, Long>()

    private lateinit var drawer: DrawerLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var tabsRow: LinearLayout
    private lateinit var status: TextView
    private lateinit var body: LinearLayout
    private lateinit var webView: WebView
    private lateinit var divider: View
    private lateinit var termPanel: LinearLayout
    private lateinit var terminal: TerminalView
    private lateinit var debugPanel: DebugPanel
    private lateinit var termHeader: LinearLayout
    private lateinit var debugBar: View
    private lateinit var inputRow: LinearLayout
    private lateinit var inputField: EditText
    private lateinit var explorerList: RecyclerView
    private lateinit var projectTitle: TextView
    private lateinit var backBtn: TextView
    private val panelTabs = HashMap<String, TextView>()
    private var panelMode = "term"
    private var termVisible = false
    private var runStatus = ""
    private val inputHistory = ArrayList<String>(); private var histPos = 0
    private var lastRun: (() -> Unit)? = null
    private var runAlias: Pair<String, Tab>? = null
    private var firstPause = true

    private var pendingCreate: ((Uri) -> Unit)? = null
    private var pendingOpen: ((Uri) -> Unit)? = null
    private val createDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> u?.let { pendingCreate?.invoke(it) }; pendingCreate = null }
    private val openDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { pendingOpen?.invoke(it) }; pendingOpen = null }
    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> u?.let { importTree(it) } }

    private data class Node(val f: File, val depth: Int)
    private var nodes = listOf<Node>()
    private val expanded = HashSet<String>()

    // ------------------------------------------------------------------------------------------ lifecycle
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (!Prefs.bool("onboarded", false)) { startActivity(Intent(this, OnboardingActivity::class.java)); finish(); return }
        ws = Workspace(this)
        exec = ExecController(this)
        buildUi()
        editor = EditorHost(this, webView, this)
        editor.applyTheme(); editor.applyConfig()
        if (ws.projectNames().isEmpty()) ws.createProject("MyProject")
        curProject = Prefs.str("curProject", "").takeIf { it.isNotEmpty() && ws.project(it).exists() } ?: ws.projectNames().first()
        projectTitle.text = curProject; rebuildExplorer()
        restoreSession()
        if (tabs.isEmpty()) { val f = File(ws.project(curProject), ws.entryOf(curProject)); if (f.exists()) openFileTab(f) }
        handleIntent(intent)
        (getSystemService(Context.INPUT_SERVICE) as InputManager).registerInputDeviceListener(this, null)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    drawer.isDrawerOpen(GravityCompat.START) -> drawer.closeDrawers()
                    termVisible && !Prefs.bool("splitDefault", true) -> showTerminal(false)
                    tabs.any { it.dirty } && !Prefs.bool("autosave", true) -> confirmExit()
                    else -> finish()
                }
            }
        })
        applyLayout(); updateStatus()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (::ws.isInitialized) handleIntent(intent) }
    override fun onResume() {
        super.onResume()
        if (!::editor.isInitialized) return
        editor.applyTheme(); editor.applyConfig(); terminal.applyFont(); applyLayout(); buildMenu(); checkExternalChanges(); updateStatus()
        buildExtraKeysVisibility()
    }
    override fun onPause() { super.onPause(); if (::editor.isInitialized) { saveSession(); tabs.filter { it.dirty }.forEach { t -> editor.getText(t.id) { writeRecovery(t, it) } } } }
    override fun onDestroy() {
        super.onDestroy()
        if (::editor.isInitialized) (getSystemService(Context.INPUT_SERVICE) as InputManager).unregisterInputDeviceListener(this)
    }

    // ------------------------------------------------------------------------------------------ UI construction
    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        drawer = DrawerLayout(this)
        val content = linear(this)

        toolbar = MaterialToolbar(this).apply {
            setBackgroundColor(color(R.color.bg_secondary)); title = "PyCode"; setTitleTextColor(color(R.color.text))
            navigationIcon = getDrawable(R.drawable.ic_menu)
            logo = getDrawable(R.drawable.pycode_logo)
            setNavigationOnClickListener { drawer.openDrawer(GravityCompat.START) }
            setOnMenuItemClickListener { onMenu(it.itemId) }
        }
        content.addView(toolbar, lp(MATCH, dp(52)))
        toolbar.post { toolbar.logo?.setBounds(0, 0, dp(28), dp(28)) }
        buildMenu()

        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(color(R.color.bg_main)) }
        tabsRow = linear(this, false); tabScroll.addView(tabsRow)
        content.addView(tabScroll, lp(MATCH, dp(38)))

        status = label(this, "", 11f, R.color.text_secondary).apply { pad(10, 3, 10, 3); setBackgroundColor(color(R.color.bg_secondary)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        content.addView(status, lp(MATCH, WRAP))

        body = linear(this).apply { weightSumCompat(1f) }
        webView = WebView(this)
        body.addView(webView, lp(MATCH, 0, 1f))

        divider = View(this).apply {
            setBackgroundColor(color(R.color.border)); visibility = View.GONE
            pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW)
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_MOVE -> {
                        val loc = IntArray(2); body.getLocationOnScreen(loc)
                        setRatio(((e.rawY - loc[1]) / body.height).coerceIn(0.15f, 0.85f)); true
                    }
                    MotionEvent.ACTION_UP -> { Prefs.set("splitRatio", (currentRatio() * 100).toInt()); true }
                    else -> false
                }
            }
        }
        body.addView(divider, lp(MATCH, dp(12)))

        termPanel = linear(this).apply { setBackgroundColor(color(R.color.bg_panel)); visibility = View.GONE }
        buildTerminalPanel()
        body.addView(termPanel, lp(MATCH, 0, 0.4f))
        content.addView(body, lp(MATCH, 0, 1f))
        content.addView(buildExtraKeys(), lp(MATCH, WRAP))

        drawer.addView(content, DrawerLayout.LayoutParams(MATCH, MATCH))
        drawer.addView(buildDrawer(), DrawerLayout.LayoutParams(dp(300), MATCH).apply { gravity = Gravity.START })
        setContentView(drawer)
    }

    private fun LinearLayout.weightSumCompat(w: Float) { weightSum = w }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(color(R.color.text)); pad(12, 8, 12, 8); isClickable = true
        setOnClickListener { onClick() }
    }

    private fun buildTerminalPanel() {
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(color(R.color.bg_secondary)) }
        termHeader = linear(this, false)
        for ((k, t) in listOf("term" to "TERMINAL", "vars" to "Variables", "stack" to "Call Stack", "watch" to "Watch")) {
            val c = chip(t) { setPanelMode(k) }; panelTabs[k] = c; termHeader.addView(c)
        }
        termHeader.addView(chip("▶ Run again") { lastRun?.invoke() ?: toast("Nothing to run yet") })
        termHeader.addView(chip("■ Stop") { stopRun() })
        termHeader.addView(chip("Clear") { terminal.clear() })
        termHeader.addView(chip("Copy") { copyToClip(terminal.allText()); toast("Output copied") })
        termHeader.addView(chip("Export") { exportTerminal() })
        termHeader.addView(chip("Hide") { showTerminal(false) })
        backBtn = chip("← Editor") { showTerminal(false) }
        termHeader.addView(backBtn)
        hs.addView(termHeader); termPanel.addView(hs, lp(MATCH, WRAP))

        val dbgScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; visibility = View.GONE; setBackgroundColor(color(R.color.bg_main)) }
        val dbg = linear(this, false)
        for ((t, c) in listOf("▶ Continue" to "continue", "⏸ Pause" to "pause", "⤼ Step Over" to "over", "↓ Step Into" to "into", "↑ Step Out" to "out"))
            dbg.addView(chip(t) { exec.dbg(c) }.apply { setTextColor(color(R.color.accent)) })
        dbg.addView(chip("■ Stop") { stopRun() }.apply { setTextColor(color(R.color.error)) })
        dbgScroll.addView(dbg); debugBar = dbgScroll; termPanel.addView(dbgScroll, lp(MATCH, WRAP))

        val frame = FrameLayout(this)
        terminal = TerminalView(this)
        debugPanel = DebugPanel(this, { f, l -> showLocation(f, l, 0) }, { addWatchDialog() }, { removeWatch(it) })
        debugPanel.visibility = View.GONE
        frame.addView(terminal, FrameLayout.LayoutParams(MATCH, MATCH)); frame.addView(debugPanel, FrameLayout.LayoutParams(MATCH, MATCH))
        termPanel.addView(frame, lp(MATCH, 0, 1f))

        inputRow = linear(this, false).apply { visibility = View.GONE; setBackgroundColor(color(R.color.bg_secondary)); pad(6, 4, 6, 4) }
        inputField = EditText(this).apply {
            setSingleLine(); typeface = android.graphics.Typeface.MONOSPACE; setTextColor(color(R.color.accent)); imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, a, ev -> if (a == EditorInfo.IME_ACTION_SEND || (ev?.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) { submitInput(); true } else false }
            setOnKeyListener { _, code, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) false
                else if (code == KeyEvent.KEYCODE_DPAD_UP && inputHistory.isNotEmpty()) { histPos = maxOf(histPos - 1, 0); setText(inputHistory[histPos]); setSelection(text.length); true }
                else if (code == KeyEvent.KEYCODE_DPAD_DOWN && inputHistory.isNotEmpty()) { histPos = minOf(histPos + 1, inputHistory.size); setText(inputHistory.getOrNull(histPos) ?: ""); setSelection(text.length); true }
                else if (code == KeyEvent.KEYCODE_D && ev.isCtrlPressed) { sendEof(); true } else false
            }
        }
        inputRow.addView(inputField, lp(0, WRAP, 1f))
        inputRow.addView(chip("Send") { submitInput() }); inputRow.addView(chip("EOF") { sendEof() })
        termPanel.addView(inputRow, lp(MATCH, WRAP))
        setPanelMode("term")
    }

    private fun buildExtraKeys(): View {
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(color(R.color.bg_secondary)); tag = "extrakeys" }
        val row = linear(this, false)
        val keys = listOf("Tab" to "\u0000tab", "(" to "(", ")" to ")", "[" to "[", "]" to "]", "{" to "{", "}" to "}", ":" to ":", "\"" to "\"", "'" to "'", "=" to "=", "#" to "#",
            "←" to "\u0000left", "→" to "\u0000right", "↑" to "\u0000up", "↓" to "\u0000down")
        for ((lbl, v) in keys) row.addView(chip(lbl) {
            when (v) {
                "\u0000tab" -> editor.insert(" ".repeat(Prefs.int("indentWidth", 4)))
                "\u0000left" -> editor.cmd("left"); "\u0000right" -> editor.cmd("right"); "\u0000up" -> editor.cmd("up"); "\u0000down" -> editor.cmd("down")
                else -> editor.insert(v)
            }
        }.apply { minWidth = dp(44); gravity = Gravity.CENTER })
        hs.addView(row)
        return hs
    }
    private fun buildExtraKeysVisibility() { (findViewById<ViewGroup>(android.R.id.content)).findViewWithTag<View>("extrakeys")?.visibility = if (Prefs.bool("extraKeys", true)) View.VISIBLE else View.GONE }

    private fun buildDrawer(): View {
        val col = linear(this).apply { setBackgroundColor(color(R.color.bg_secondary)); isClickable = true }
        projectTitle = label(this, "", 17f, R.color.accent).apply { pad(14, 14, 14, 6); setOnClickListener { projectMenu() } }
        col.addView(projectTitle)
        val actions = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = linear(this, false)
        row.addView(chip("+ File") { newFileIn(ws.project(curProject)) }); row.addView(chip("+ Folder") { newFolderIn(ws.project(curProject)) })
        row.addView(chip("Search") { searchProjectDialog() }); row.addView(chip("Project ▾") { projectMenu() })
        actions.addView(row); col.addView(actions)
        explorerList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = object : RecyclerView.Adapter<TerminalView.VH>() {
                override fun onCreateViewHolder(p: ViewGroup, t: Int) = TerminalView.VH(TextView(p.context).apply {
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP); setTextColor(color(R.color.text)); textSize = 14f; pad(8, 9, 8, 9)
                })
                override fun getItemCount() = nodes.size
                override fun onBindViewHolder(h: TerminalView.VH, i: Int) {
                    val n = nodes[i]; val tv = h.itemView as TextView
                    tv.setPadding(dp(10 + n.depth * 16), dp(9), dp(8), dp(9))
                    val isEntry = !n.f.isDirectory && n.f.relativeTo(ws.project(curProject)).path == ws.entryOf(curProject)
                    tv.text = (if (n.f.isDirectory) (if (n.f.absolutePath in expanded) "▾ " else "▸ ") else "   ") + n.f.name + (if (isEntry) "  ★" else "")
                    tv.setOnClickListener { if (n.f.isDirectory) { toggleDir(n.f) } else { openFileTab(n.f); drawer.closeDrawers() } }
                    tv.setOnLongClickListener { nodeMenu(tv, n.f); true }
                }
            }
        }
        col.addView(explorerList, lp(MATCH, 0, 1f))
        return col
    }

    // ------------------------------------------------------------------------------------------ menu / actions
    private fun buildMenu() {
        val m = toolbar.menu; m.clear()
        fun add(id: Int, t: String, icon: Int? = null, show: Int = MenuItem.SHOW_AS_ACTION_NEVER): MenuItem =
            m.add(0, id, id, t).also { if (icon != null) it.setIcon(icon); it.setShowAsAction(show) }
        add(M_RUN, if (exec.running) "Stop" else "Run", if (exec.running) R.drawable.ic_stop else R.drawable.ic_play, MenuItem.SHOW_AS_ACTION_ALWAYS)
        add(M_SAVE, "Save", R.drawable.ic_save, MenuItem.SHOW_AS_ACTION_IF_ROOM)
        add(M_NEW, "New File", R.drawable.ic_add, MenuItem.SHOW_AS_ACTION_IF_ROOM)
        add(M_OPEN, "Open File"); add(M_PROJECT, "Open Project"); add(M_RECENT, "Recent Files"); add(M_SAVEAS, "Save As…")
        add(M_SPLIT, "Split View (editor + terminal)").apply { isCheckable = true; isChecked = Prefs.bool("splitDefault", true) }
        add(M_TERM, "Terminal"); add(M_DEBUG, "Run with Debugging"); add(M_ENTRY, "Run project entry point")
        add(M_FIND, "Find"); add(M_REPLACE, "Replace"); add(M_GOTO, "Go to Line"); add(M_FOLD, "Fold all / unfold all"); add(M_FORMAT, "Format Code")
        add(M_EXPORT_FILE, "Export current file"); add(M_PALETTE, "Command Palette"); add(M_PKGS, "Package Manager")
        add(M_SHORTCUTS, "Keyboard shortcuts"); add(M_SETTINGS, "Settings")
    }

    private fun onMenu(id: Int): Boolean {
        when (id) {
            M_RUN -> if (exec.running) stopRun() else perform(Act.RUN)
            M_SAVE -> perform(Act.SAVE); M_SAVEAS -> perform(Act.SAVE_AS); M_NEW -> perform(Act.NEW); M_OPEN -> perform(Act.OPEN)
            M_PROJECT -> projectMenu(); M_RECENT -> recentDialog()
            M_SPLIT -> { Prefs.set("splitDefault", !Prefs.bool("splitDefault", true)); buildMenu(); applyLayout() }
            M_TERM -> showTerminal(!termVisible); M_DEBUG -> perform(Act.DEBUG); M_ENTRY -> runEntry()
            M_FIND -> perform(Act.FIND); M_REPLACE -> perform(Act.REPLACE); M_GOTO -> perform(Act.GOTO); M_FORMAT -> perform(Act.FORMAT)
            M_FOLD -> editor.cmd("foldAll")
            M_EXPORT_FILE -> exportCurrent(); M_PALETTE -> perform(Act.PALETTE)
            M_PKGS -> startActivity(Intent(this, PackagesActivity::class.java))
            M_SHORTCUTS -> startActivity(Intent(this, ShortcutsActivity::class.java))
            M_SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
        }
        return true
    }

    private fun perform(a: Act): Boolean {
        when (a) {
            Act.RUN, Act.RUN_F5 -> if (exec.running) toast("Already running - stop it first") else runCurrent(false)
            Act.DEBUG -> if (exec.running) toast("Already running - stop it first") else runCurrent(true)
            Act.SAVE -> current?.let { saveTab(it, manual = true) } ?: toast("No file open")
            Act.SAVE_AS -> current?.let { saveAs(it) }
            Act.NEW -> newFileIn(ws.project(curProject))
            Act.OPEN -> { pendingOpen = { openUri(it) }; openDoc.launch(arrayOf("*/*")) }
            Act.CLOSE_TAB -> current?.let { closeTab(it) }
            Act.REOPEN -> reopenClosed()
    
