package dev.pycode.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.pycode.app.data.Prefs

/** Virtualised terminal: one RecyclerView row per output line, capped by the "output history" setting. */
class TerminalView(ctx: Context) : RecyclerView(ctx) {
    private val lines = ArrayList<SpannableStringBuilder>()
    private var openLine = false // last line has no trailing newline yet
    private var fontSize = 14f
    private val lm = LinearLayoutManager(ctx)

    companion object {
        const val STDOUT = "stdout"; const val STDERR = "stderr"; const val INPUT = "input"; const val INFO = "info"
        fun colorFor(kind: String) = when (kind) {
            STDERR -> Color.parseColor("#FF5555"); INPUT -> Color.parseColor("#35D6A0")
            INFO -> Color.parseColor("#8B949E"); "warn" -> Color.parseColor("#E3B341"); else -> Color.parseColor("#E6EDF3")
        }
    }

    init {
        layoutManager = lm
        itemAnimator = null
        setBackgroundColor(Color.parseColor("#10151D"))
        adapter = object : Adapter<VH>() {
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(TextView(p.context).apply {
                typeface = Typeface.MONOSPACE; layoutParams = LayoutParams(MATCH, WRAP); setPadding(context.dp(14), context.dp(1), context.dp(14), context.dp(1)); setLineSpacing(context.dp(3).toFloat(), 1f)
                movementMethod = LinkMovementMethod.getInstance(); setTextColor(Color.parseColor("#E6EDF3"))
            })
            override fun getItemCount() = lines.size
            override fun onBindViewHolder(h: VH, i: Int) { (h.itemView as TextView).apply { textSize = fontSize; text = lines[i].ifEmpty { " " } } }
        }
        applyFont()
    }
    class VH(v: View) : ViewHolder(v)

    fun applyFont() { fontSize = Prefs.int("termFontSize", 14).toFloat(); adapter?.notifyDataSetChanged() }

    fun append(text: String, kind: String = STDOUT) {
        if (text.isEmpty()) return
        val atBottom = !canScrollVertically(1)
        val color = colorFor(kind)
        val parts = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val before = lines.size
        parts.forEachIndexed { i, seg ->
            if (i > 0) openLine = false
            if (lines.isEmpty() || !openLine) { lines.add(SpannableStringBuilder()); openLine = true }
            if (seg.isNotEmpty()) {
                val sb = lines.last(); val s = sb.length
                sb.append(seg); sb.setSpan(ForegroundColorSpan(color), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (i < parts.size - 1) openLine = false
        }
        val cap = Prefs.int("termHistory", 5000)
        var removed = 0
        while (lines.size > cap) { lines.removeAt(0); removed++ }
        if (removed > 0) adapter?.notifyDataSetChanged()
        else { adapter?.notifyItemChanged(maxOf(before - 1, 0)); if (lines.size > before) adapter?.notifyItemRangeInserted(before, lines.size - before) }
        if (atBottom) scrollToPosition(maxOf(lines.size - 1, 0))
    }

    /** Appends a clickable line (used for traceback locations). */
    fun appendLink(text: String, kind: String, onClick: () -> Unit) {
        if (openLine) append("\n", kind)
        val sb = SpannableStringBuilder(text)
        sb.setSpan(ForegroundColorSpan(colorFor(kind)), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(object : ClickableSpan() {
            override fun onClick(w: View) = onClick()
            override fun updateDrawState(ds: TextPaint) { ds.color = Color.parseColor("#58A6FF"); ds.isUnderlineText = true }
        }, 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        lines.add(sb); openLine = false
        adapter?.notifyItemInserted(lines.size - 1); scrollToPosition(lines.size - 1)
    }

    fun clear() { lines.clear(); openLine = false; adapter?.notifyDataSetChanged() }
    fun allText(): String = lines.joinToString("\n") { it.toString() }
}
