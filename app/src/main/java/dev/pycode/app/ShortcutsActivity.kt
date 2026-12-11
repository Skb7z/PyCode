package dev.pycode.app

import android.app.AlertDialog
import android.os.Bundle
import android.view.KeyEvent
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class ShortcutsActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private var filter = ""

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = linear(this)
        val search = EditText(this).apply { hint = "Search shortcuts…"; setSingleLine(); addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) { filter = e.toString(); render() }
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        }) }
        val reset = Button(this).apply { text = "Restore defaults"; setOnClickListener { Shortcuts.reset(); render() } }
        root.addView(search, lp(MATCH, WRAP)); root.addView(reset, lp(MATCH, WRAP))
        list = linear(this); root.addView(ScrollView(this).apply { addView(list) }, lp(MATCH, 0, 1f))
        setContentView(root); render()
    }

    private fun render() {
        list.removeAllViews()
        val conflicts = Shortcuts.conflicts()
        for (a in Act.values().filter { it.title.contains(filter, true) || Shortcuts.combo(a = it).contains(filter, true) }) {
            val c = Shortcuts.combo(a); val bad = conflicts.containsKey(c)
            val r = linear(this, false).apply { pad(16, 14, 16, 14); gravity = android.view.Gravity.CENTER_VERTICAL }
            r.addView(label(this, a.title, 15f), lp(0, WRAP, 1f))
            r.addView(label(this, (if (c.isEmpty()) "(none)" else c) + if (bad) "  ⚠ conflict" else "", 13f, if (bad) R.color.error else R.color.accent, true))
            r.setOnClickListener { edit(a) }
            list.addView(r)
        }
    }

    private fun edit(a: Act) {
        val et = EditText(this).apply { setText(Shortcuts.combo(a)); hint = "e.g. Ctrl+Shift+K  (or press the keys)"; setSingleLine() }
        et.setOnKeyListener { _, _, ev ->
            if (ev.action == KeyEvent.ACTION_DOWN) { Shortcuts.fromEvent(ev)?.let { et.setText(it); et.setSelection(it.length); true } ?: false } else false
        }
        val box = linear(this).apply { pad(20, 8, 20, 0); addView(et) }
        AlertDialog.Builder(this).setTitle(a.title).setMessage("Type or press the new shortcut. Leave empty to remove it.").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val v = et.text.toString().trim()
                val clash = if (v.isEmpty()) null else Act.values().firstOrNull { it != a && Shortcuts.combo(it) == v }
                if (clash != null) AlertDialog.Builder(this).setTitle("Conflict").setMessage("$v is already used by \"${clash.title}\".")
                    .setPositiveButton("Reassign here") { _, _ -> Shortcuts.set(clash, ""); Shortcuts.set(a, v); render() }
                    .setNegativeButton("Keep both (conflict)") { _, _ -> Shortcuts.set(a, v); render() }.show()
                else { Shortcuts.set(a, v); render() }
            }
            .setNeutralButton("Default") { _, _ -> Shortcuts.set(a, a.def); render() }.setNegativeButton("Cancel", null).show()
    }
}
