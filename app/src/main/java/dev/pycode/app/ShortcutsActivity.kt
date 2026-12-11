package dev.pycode.app

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class ShortcutsActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private var filter = ""

    private val groups = listOf(
        "Run" to listOf(Act.RUN, Act.DEBUG, Act.BREAKPOINT),
        "File" to listOf(Act.SAVE, Act.SAVE_AS, Act.NEW, Act.OPEN, Act.CLOSE_TAB, Act.REOPEN),
        "Edit" to listOf(Act.UNDO, Act.REDO, Act.CUT, Act.COPY, Act.PASTE, Act.SELECT_ALL, Act.FIND, Act.REPLACE, Act.GOTO, Act.COMMENT, Act.FORMAT),
        "View" to listOf(Act.FONT_INC, Act.FONT_DEC, Act.PALETTE),
    )

    private fun pretty(k: String) = when (k) {
        "Slash" -> "/"; "Plus" -> "+"; "Minus" -> "−"; "Comma" -> ","; "Period" -> "."; "LBracket" -> "["; "RBracket" -> "]"; else -> k
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }

        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(4, 0, 16, 0) }
        bar.addView(TextView(this).apply { text = "←"; textSize = 24f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true; setOnClickListener { finish() } }, lp(dp(52), dp(52)))
        bar.addView(label(this, "Keyboard shortcuts", 19f).apply { setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        bar.addView(TextView(this).apply {
            text = "Reset"; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.accent)); pad(14, 7, 14, 7); isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setStroke(dp(1), color(R.color.accent)) }
            setOnClickListener { Shortcuts.reset(); render() }
        })
        root.addView(bar, lp(MATCH, dp(52)))

        root.addView(label(this, "For a Bluetooth / USB keyboard. Tap a row to change its keys.", 12f, R.color.text_secondary).apply { pad(18, 2, 18, 8) })

        val search = EditText(this).apply {
            hint = "Search shortcuts…"; setHintTextColor(color(R.color.text_secondary)); setTextColor(color(R.color.text)); textSize = 15f; setSingleLine(); pad(16, 12, 16, 12)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0); compoundDrawablePadding = dp(10)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable?) { filter = e.toString().trim(); render() }
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            })
        }
        root.addView(search, lp(MATCH, WRAP).apply { setMargins(dp(16), dp(2), dp(16), dp(6)) })

        list = linear(this).apply { pad(16, 0, 16, 24) }
        root.addView(ScrollView(this).apply { addView(list) }, lp(MATCH, 0, 1f))
        setContentView(root); render()
    }

    private fun keyChip(t: String, warn: Boolean): TextView = TextView(this).apply {
        text = t; textSize = 12f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(if (warn) R.color.error else R.color.accent)); pad(9, 4, 9, 4); gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(color(R.color.bg_editor)); setStroke(dp(1), color(if (warn) R.color.error else R.color.border)) }
    }

    private fun render() {
        list.removeAllViews()
        val conflicts = Shortcuts.conflicts()
        for ((g, acts) in groups) {
            val shown = acts.filter { filter.isEmpty() || it.title.contains(filter, true) || Shortcuts.combo(it).contains(filter, true) }
            if (shown.isEmpty()) continue
            list.addView(label(this, g.uppercase(), 12f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.12f; pad(6, 16, 6, 8) })
            val card = linear(this).apply { background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) } }
            shown.forEachIndexed { i, a ->
                val c = Shortcuts.combo(a); val bad = conflicts.containsKey(c)
                val r = linear(this, false).apply { pad(16, 13, 14, 13); gravity = Gravity.CENTER_VERTICAL; isClickable = true; setOnClickListener { edit(a) } }
                r.addView(label(this, a.title, 15f), lp(0, WRAP, 1f))
                if (c.isEmpty()) r.addView(label(this, "Not set", 12f, R.color.text_secondary))
                else c.split("+").forEachIndexed { k, part -> r.addView(keyChip(pretty(part), bad), lp(WRAP, WRAP).apply { if (k > 0) leftMargin = dp(4) }) }
                card.addView(r)
                if (i < shown.size - 1) card.addView(View(this).apply { setBackgroundColor(color(R.color.border)) }, lp(MATCH, 1).apply { leftMargin = dp(16) })
            }
            list.addView(card)
        }
        if (list.childCount == 0) list.addView(label(this, "No shortcut matches “$filter”.", 13f, R.color.text_secondary).apply { pad(8, 24, 8, 24) })
    }

    private fun edit(a: Act) {
        val et = EditText(this).apply { setText(Shortcuts.combo(a)); hint = "e.g. Ctrl+Shift+K  (or press the keys)"; setSingleLine() }
        et.setOnKeyListener { _, _, ev ->
            if (ev.action == KeyEvent.ACTION_DOWN) { Shortcuts.fromEvent(ev)?.let { et.setText(it); et.setSelection(it.length); true } ?: false } else false
        }
        val box = linear(this).apply { pad(20, 8, 20, 0); addView(et) }
        AlertDialog.Builder(this).setTitle(a.title).setMessage("Press the new keys on your keyboard, or type them. Leave empty to remove the shortcut.").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val v = et.text.toString().trim()
                if (v.equals("Esc", true)) { Toast.makeText(this, "Esc is reserved for closing panels.", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                val clash = if (v.isEmpty()) null else Act.values().firstOrNull { it != a && Shortcuts.combo(it) == v }
                if (clash != null) AlertDialog.Builder(this).setTitle("Already used").setMessage("$v is already used by \"${clash.title}\".")
                    .setPositiveButton("Use it here instead") { _, _ -> Shortcuts.set(clash, ""); Shortcuts.set(a, v); render() }
                    .setNegativeButton("Cancel", null).show()
                else { Shortcuts.set(a, v); render() }
            }
            .setNeutralButton("Default") { _, _ -> Shortcuts.set(a, a.def); render() }.setNegativeButton("Cancel", null).show()
    }
}
