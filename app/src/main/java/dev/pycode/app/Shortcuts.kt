package dev.pycode.app

import android.view.KeyEvent
import dev.pycode.app.data.Prefs

/** Every user-visible action that can have a keyboard shortcut. */
enum class Act(val id: String, val title: String, val def: String) {
    RUN("run", "Run Python file", "Ctrl+R"), RUN_F5("run_f5", "Run Python file (F5)", "F5"),
    DEBUG("debug", "Run with Debugging", "Ctrl+Shift+R"),
    SAVE("save", "Save", "Ctrl+S"), SAVE_AS("save_as", "Save As", "Ctrl+Shift+S"),
    NEW("new_file", "New File", "Ctrl+N"), OPEN("open_file", "Open File", "Ctrl+O"),
    CLOSE_TAB("close_tab", "Close Tab", "Ctrl+W"), REOPEN("reopen_tab", "Reopen Closed Tab", "Ctrl+Shift+T"),
    UNDO("undo", "Undo", "Ctrl+Z"), REDO("redo", "Redo", "Ctrl+Y"),
    COPY("copy", "Copy", "Ctrl+C"), PASTE("paste", "Paste", "Ctrl+V"), CUT("cut", "Cut", "Ctrl+X"), SELECT_ALL("select_all", "Select All", "Ctrl+A"),
    FIND("find", "Find", "Ctrl+F"), REPLACE("replace", "Replace", "Ctrl+H"), GOTO("goto_line", "Go to Line", "Ctrl+G"),
    COMMENT("toggle_comment", "Toggle Comment", "Ctrl+Slash"),
    FONT_INC("font_inc", "Increase Font", "Ctrl+Plus"), FONT_DEC("font_dec", "Decrease Font", "Ctrl+Minus"),
    PALETTE("palette", "Command Palette", "Ctrl+Shift+P"), BREAKPOINT("toggle_bp", "Toggle Breakpoint", "F9"),
    CLOSE_POPUP("close_popup", "Close Popup / Panel", "Esc"), FORMAT("format", "Format Code", "Ctrl+Alt+L");

    companion object { fun byId(id: String) = values().firstOrNull { it.id == id } }
}

object Shortcuts {
    private var reverse: Map<String, Act>? = null

    fun combo(a: Act): String = Prefs.str("sc.${a.id}", a.def)
    fun set(a: Act, combo: String) { Prefs.set("sc.${a.id}", combo); reverse = null }
    fun reset() { Act.values().forEach { Prefs.remove("sc.${it.id}") }; reverse = null }
    fun find(combo: String): Act? {
        val r = reverse ?: Act.values().filter { combo(it).isNotEmpty() }.associateBy { combo(it) }.also { reverse = it }
        return r[combo]
    }
    /** Actions sharing a combo with another action. */
    fun conflicts(): Map<String, List<Act>> = Act.values().filter { combo(it).isNotEmpty() }.groupBy { combo(it) }.filter { it.value.size > 1 }

    fun keyName(code: Int): String? = when (code) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (code - KeyEvent.KEYCODE_A)).toString()
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0' + (code - KeyEvent.KEYCODE_0)).toString()
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F" + (code - KeyEvent.KEYCODE_F1 + 1)
        KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_NUMPAD_DIVIDE -> "Slash"
        KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> "Plus"
        KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> "Minus"
        KeyEvent.KEYCODE_ENTER -> "Enter"; KeyEvent.KEYCODE_TAB -> "Tab"; KeyEvent.KEYCODE_ESCAPE -> "Esc"
        KeyEvent.KEYCODE_SPACE -> "Space"; KeyEvent.KEYCODE_COMMA -> "Comma"; KeyEvent.KEYCODE_PERIOD -> "Period"
        KeyEvent.KEYCODE_LEFT_BRACKET -> "LBracket"; KeyEvent.KEYCODE_RIGHT_BRACKET -> "RBracket"
        else -> null
    }

    /** Normalised combo string such as "Ctrl+Shift+S", or null when the event is not a shortcut candidate. */
    fun fromEvent(e: KeyEvent): String? {
        val key = keyName(e.keyCode) ?: return null
        val ctrl = e.isCtrlPressed; val alt = e.isAltPressed; val shift = e.isShiftPressed
        val fn = key.startsWith("F") && key.length > 1 && key[1].isDigit()
        if (!ctrl && !alt && !fn && key != "Esc") return null
        val sb = ArrayList<String>()
        if (ctrl) sb += "Ctrl"; if (alt) sb += "Alt"
        if (shift && key != "Plus") sb += "Shift"
        sb += key
        return sb.joinToString("+")
    }
}
