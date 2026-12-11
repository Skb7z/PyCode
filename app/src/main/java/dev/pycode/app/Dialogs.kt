package dev.pycode.app

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

object Dialogs {
    fun prompt(a: Activity, title: String, initial: String = "", hint: String = "", ok: String = "OK", onOk: (String) -> Unit) {
        val et = EditText(a).apply { setText(initial); this.hint = hint; setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT; selectAll(); setTextColor(a.color(R.color.text)) }
        val box = linear(a).apply { pad(20, 8, 20, 0); addView(et, lp(MATCH, WRAP)) }
        val d = AlertDialog.Builder(a).setTitle(title).setView(box).setPositiveButton(ok) { _, _ -> onOk(et.text.toString()) }.setNegativeButton("Cancel", null).create()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
    }

    fun confirm(a: Activity, title: String, msg: String, ok: String = "OK", onOk: () -> Unit) {
        AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton(ok) { _, _ -> onOk() }.setNegativeButton("Cancel", null).show()
    }

    fun choose(a: Activity, title: String, items: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(a).setTitle(title).setItems(items.toTypedArray()) { _, i -> onPick(i) }.show()
    }

    fun message(a: Activity, title: String, msg: String) {
        AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    /** Runs [work] on a background thread, streaming its log lines into a dialog. Result text is appended at the end. */
    fun runWithLog(a: Activity, title: String, work: (PkgCallback) -> String, onDone: () -> Unit = {}) {
        val log = TextView(a).apply { typeface = android.graphics.Typeface.MONOSPACE; textSize = 12f; setTextColor(a.color(R.color.text)); pad(12, 8, 12, 8) }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val sv = ScrollView(a).apply { addView(log) }
        val box = linear(a).apply { addView(bar, lp(MATCH, WRAP)); addView(sv, lp(MATCH, a.dp(260))) }
        val d = AlertDialog.Builder(a).setTitle(title).setView(box).setCancelable(false).setPositiveButton("Close", null).create()
        d.show(); d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
        val cb = PkgCallback({ s -> a.runOnUiThread { log.append(s + "\n"); sv.post { sv.fullScroll(ScrollView.FOCUS_DOWN) } } }, { p -> a.runOnUiThread { bar.progress = p } })
        Thread {
            val res = try { work(cb) } catch (t: Throwable) { "Failed: " + (t.message ?: t.toString()) }
            a.runOnUiThread { log.append("\n$res\n"); d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true; onDone() }
        }.start()
    }
}
