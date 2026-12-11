package dev.pycode.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import dev.pycode.app.data.Prefs

class OnboardingActivity : AppCompatActivity() {
    private val libs = listOf("numpy", "opencv-python", "pandas", "requests", "matplotlib", "tensorflow")
    private val checked = HashMap<String, org.json.JSONObject>()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val col = linear(this).apply { pad(18, 18, 18, 24) }
        col.addView(ImageView(this).apply { setImageResource(R.drawable.pycode_logo) }, lp(dp(120), dp(120)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
        col.addView(label(this, "Welcome to PyCode", 24f, R.color.accent))
        col.addView(label(this, "Python 3.13 is already bundled - you can start coding right away. Everything works offline.", 14f, R.color.text_secondary).apply { pad(0, 6, 0, 14) })

        col.addView(label(this, "Editor theme", 16f)); 
        val themeSp = Spinner(this).apply { adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, Themes.names); setSelection(Themes.names.indexOf(Prefs.str("theme", "PyCode Dark")).coerceAtLeast(0)) }
        col.addView(themeSp)
        col.addView(label(this, "Font size", 16f).apply { pad(0, 12, 0, 0) })
        val fs = SeekBar(this).apply { max = 20; progress = Prefs.int("fontSize", 14) - 8 }
        val fsLabel = label(this, "${Prefs.int("fontSize", 14)} px", 13f, R.color.text_secondary)
        fs.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { fsLabel.text = "${p + 8} px" }
            override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        col.addView(fs); col.addView(fsLabel)

        col.addView(label(this, "Keyboard shortcuts (hardware keyboard)", 16f).apply { pad(0, 14, 0, 4) })
        col.addView(label(this, Act.values().take(12).joinToString("\n") { "${Shortcuts.combo(it)}  -  ${it.title}" } + "\n…and more in Settings > Keyboard & Mouse", 12f, R.color.text_secondary, true))

        col.addView(label(this, "Optional libraries", 16f).apply { pad(0, 16, 0, 2) })
        val st = StatFs(filesDir.absolutePath)
        col.addView(label(this, "Device: ${Pkg.abi}, Python 3.13, Android ${Build.VERSION.SDK_INT}. Free space: ${fmtBytes(st.availableBytes)}. Nothing is downloaded unless you tap Install. Tap Check first - it asks PyPI/Chaquopy whether a wheel really exists for this device.", 12f, R.color.text_secondary))
        val libBox = linear(this); col.addView(libBox)
        for (n in libs) libBox.addView(libRow(n))

        col.addView(Button(this).apply { text = "Start coding"; setOnClickListener {
            Prefs.set("theme", Themes.names[themeSp.selectedItemPosition]); Prefs.set("fontSize", fs.progress + 8); Prefs.set("onboarded", true)
            startActivity(Intent(this@OnboardingActivity, MainActivity::class.java)); finish()
        } }, lp(MATCH, WRAP).apply { topMargin = dp(18) })
        col.addView(Button(this).apply { text = "Skip library installation"; setOnClickListener { Prefs.set("onboarded", true); startActivity(Intent(this@OnboardingActivity, MainActivity::class.java)); finish() } }, lp(MATCH, WRAP))
        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun libRow(n: String): LinearLayout {
        val r = linear(this, false).apply { pad(0, 8, 0, 8); gravity = android.view.Gravity.CENTER_VERTICAL }
        val c = linear(this); val status = label(this, "Not checked", 12f, R.color.text_secondary)
        c.addView(label(this, n, 15f)); c.addView(status); r.addView(c, lp(0, WRAP, 1f))
        val btn = Button(this).apply { text = "Check" }
        btn.setOnClickListener {
            if (btn.text == "Install") {
                Dialogs.runWithLog(this@OnboardingActivity, "Installing $n", { cb -> val x = Pkg.install(n, cb); (if (x.getBoolean("ok")) "SUCCESS: " else "FAILED: ") + x.getString("message") }) { status.text = "Done - see Package Manager" }
                return@setOnClickListener
            }
            status.text = "Checking…"; btn.isEnabled = false
            Thread {
                try {
                    val i = Pkg.info(n)
                    runOnUiThread {
                        btn.isEnabled = true
                        if (i.getString("compat") != "none") { status.text = "✓ Compatible: v${i.getString("version")} (${i.getString("source")})"; btn.text = "Install" }
                        else status.text = "✗ Not available: " + i.getString("reason")
                    }
                } catch (e: Throwable) { runOnUiThread { btn.isEnabled = true; status.text = "Could not check (offline?)" } }
            }.start()
        }
        r.addView(btn); return r
    }
}
