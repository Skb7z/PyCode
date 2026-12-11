package dev.pycode.app

import dev.pycode.app.data.Prefs
import org.json.JSONObject

object Themes {
    val names = listOf("PyCode Dark", "GitHub Dark-inspired", "Monokai", "Dracula", "One Dark", "Solarized Light", "Custom Theme")
    val fields = listOf("bg", "fg", "selection", "cursor", "lineHl", "keyword", "func", "string", "number", "comment", "cls", "operator", "constant", "error")

    private fun p(dark: Boolean, bg: String, fg: String, gutterFg: String, sel: String, cur: String, line: String, kw: String, fn: String,
                  str: String, num: String, com: String, cls: String, op: String, const: String, err: String = "#FF5555", exec: String = "#173B55") =
        mapOf("dark" to dark, "bg" to bg, "fg" to fg, "gutterFg" to gutterFg, "selection" to sel, "cursor" to cur, "lineHl" to line, "keyword" to kw,
            "func" to fn, "string" to str, "number" to num, "comment" to com, "cls" to cls, "operator" to op, "constant" to const, "error" to err,
            "exec" to exec, "errBg" to "rgba(255,85,85,0.28)", "border" to "#30363D", "panel" to line)

    private val builtin: Map<String, Map<String, Any>> = mapOf(
        "PyCode Dark" to p(true, "#0D1117", "#E6EDF3", "#6E7681", "#193B63", "#35D6A0", "#161B22", "#D2A8FF", "#58A6FF", "#7EE787", "#A5D6A7", "#8B949E", "#56D4DD", "#B1BAC4", "#FFA657"),
        "GitHub Dark-inspired" to p(true, "#0D1117", "#C9D1D9", "#6E7681", "#264F78", "#58A6FF", "#161B22", "#FF7B72", "#D2A8FF", "#A5D6FF", "#79C0FF", "#8B949E", "#FFA657", "#FF7B72", "#79C0FF"),
        "Monokai" to p(true, "#272822", "#F8F8F2", "#90908A", "#49483E", "#F8F8F0", "#3E3D32", "#F92672", "#A6E22E", "#E6DB74", "#AE81FF", "#75715E", "#66D9EF", "#F92672", "#AE81FF"),
        "Dracula" to p(true, "#282A36", "#F8F8F2", "#6272A4", "#44475A", "#F8F8F2", "#343746", "#FF79C6", "#50FA7B", "#F1FA8C", "#BD93F9", "#6272A4", "#8BE9FD", "#FF79C6", "#BD93F9"),
        "One Dark" to p(true, "#282C34", "#ABB2BF", "#636D83", "#3E4451", "#528BFF", "#2C313C", "#C678DD", "#61AFEF", "#98C379", "#D19A66", "#5C6370", "#E5C07B", "#56B6C2", "#D19A66"),
        "Solarized Light" to p(false, "#FDF6E3", "#657B83", "#93A1A1", "#EEE8D5", "#586E75", "#EEE8D5", "#859900", "#268BD2", "#2AA198", "#D33682", "#93A1A1", "#B58900", "#657B83", "#CB4B16", "#DC322F", "#D6E4F0"),
    )

    fun current(): Map<String, Any> {
        val name = Prefs.str("theme", "PyCode Dark")
        if (name == "Custom Theme") {
            val base = builtin.getValue("PyCode Dark").toMutableMap()
            for (f in fields) {
                val v = Prefs.str("ct.$f", "")
                if (v.matches(Regex("#[0-9A-Fa-f]{6}"))) base[f] = v
            }
            base["panel"] = base["lineHl"] as Any
            return base
        }
        return builtin[name] ?: builtin.getValue("PyCode Dark")
    }
    fun customDefault(f: String): String = builtin.getValue("PyCode Dark")[f] as String
    fun json(): String = JSONObject(current()).toString()
    fun isDark(): Boolean = current()["dark"] as Boolean
}
