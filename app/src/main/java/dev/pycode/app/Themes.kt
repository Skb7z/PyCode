package dev.pycode.app

import dev.pycode.app.data.Prefs
import org.json.JSONObject

object Themes {
    const val DEFAULT = "GitHub Dark"
    val names = listOf("GitHub Dark", "PyCode Dark", "Monokai")

    private fun p(dark: Boolean, bg: String, fg: String, gutterFg: String, sel: String, cur: String, line: String, kw: String, fn: String,
                  str: String, num: String, com: String, cls: String, op: String, const: String, err: String = "#FF5555", exec: String = "#173B55") =
        mapOf("dark" to dark, "bg" to bg, "fg" to fg, "gutterFg" to gutterFg, "selection" to sel, "cursor" to cur, "lineHl" to line, "keyword" to kw,
            "func" to fn, "string" to str, "number" to num, "comment" to com, "cls" to cls, "operator" to op, "constant" to const, "error" to err,
            "exec" to exec, "errBg" to "rgba(255,85,85,0.28)", "border" to "#30363D", "panel" to line)

    private val builtin: Map<String, Map<String, Any>> = mapOf(
        "PyCode Dark" to p(true, "#0D1117", "#E6EDF3", "#6E7681", "#193B63", "#35D6A0", "#161B22", "#D2A8FF", "#58A6FF", "#7EE787", "#A5D6A7", "#8B949E", "#56D4DD", "#B1BAC4", "#FFA657"),
        "GitHub Dark" to p(true, "#0D1117", "#C9D1D9", "#6E7681", "#264F78", "#58A6FF", "#161B22", "#FF7B72", "#D2A8FF", "#A5D6FF", "#79C0FF", "#8B949E", "#FFA657", "#FF7B72", "#79C0FF"),
        "Monokai" to p(true, "#272822", "#F8F8F2", "#90908A", "#49483E", "#F8F8F0", "#3E3D32", "#F92672", "#A6E22E", "#E6DB74", "#AE81FF", "#75715E", "#66D9EF", "#F92672", "#AE81FF"),
    )

    /** Name of the theme in use. Older saved names are mapped; anything unknown falls back to the default. */
    fun currentName(): String {
        val saved = Prefs.str("theme", DEFAULT)
        return when { saved == "GitHub Dark-inspired" -> "GitHub Dark"; saved in builtin -> saved; else -> DEFAULT }
    }
    fun colors(name: String): Map<String, Any> = builtin[name] ?: builtin.getValue(DEFAULT)
    fun current(): Map<String, Any> = colors(currentName())
    fun json(): String = JSONObject(current()).toString()
    fun isDark(): Boolean = current()["dark"] as Boolean
}
