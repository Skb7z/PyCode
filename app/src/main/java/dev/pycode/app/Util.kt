package dev.pycode.app

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

fun Context.dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
fun Context.color(id: Int): Int = androidx.core.content.ContextCompat.getColor(this, id)

fun fmtBytes(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.1f KB".format(b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1048576.0)
    else -> "%.2f GB".format(b / 1073741824.0)
}

fun dirSize(f: File): Long = if (f.isFile) f.length() else f.listFiles()?.sumOf { dirSize(it) } ?: 0L

fun linear(ctx: Context, vertical: Boolean = true) = LinearLayout(ctx).apply { orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun label(ctx: Context, text: String, sizeSp: Float = 14f, colorRes: Int = R.color.text, mono: Boolean = false): TextView =
    TextView(ctx).apply {
        this.text = text; textSize = sizeSp; setTextColor(ctx.color(colorRes))
        if (mono) typeface = android.graphics.Typeface.MONOSPACE
    }

fun View.pad(l: Int, t: Int, r: Int, b: Int) { setPadding(context.dp(l), context.dp(t), context.dp(r), context.dp(b)) }
