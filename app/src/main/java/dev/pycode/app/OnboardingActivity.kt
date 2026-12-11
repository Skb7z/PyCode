package dev.pycode.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import dev.pycode.app.data.Prefs

class OnboardingActivity : AppCompatActivity() {

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)

        val root = linear(this).apply {
            setBackgroundColor(color(R.color.bg_main))
            gravity = Gravity.CENTER_HORIZONTAL
            pad(24, 24, 24, 20)
        }

        // top spacer
        root.addView(android.view.View(this), lp(MATCH, 0, 1f))

        // Python logo (no name, no text)
        root.addView(
            ImageView(this).apply { setImageResource(R.drawable.ic_python) },
            lp(dp(120), dp(120)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )

        // Start button
        val start = Button(this).apply {
            text = "Start"
            textSize = 18f
            isAllCaps = false
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                setColor(color(R.color.accent)); cornerRadius = dp(28).toFloat()
            }
            setOnClickListener {
                Prefs.set("onboarded", true)
                startActivity(Intent(this@OnboardingActivity, MainActivity::class.java))
                finish()
            }
        }
        root.addView(start, lp(MATCH, dp(56)).apply { topMargin = dp(48); leftMargin = dp(16); rightMargin = dp(16) })

        // bottom spacer (bigger, so the policy sits far below the button)
        root.addView(android.view.View(this), lp(MATCH, 0, 1.6f))

        // Privacy policy (small)
        root.addView(label(this, "Privacy Policy", 12f, R.color.text_secondary).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; pad(0, 0, 0, 4)
        }, lp(MATCH, WRAP))
        root.addView(label(this,
            "PyCode is an offline Python editor and runner. Your code and files stay on your device; nothing is collected, tracked or uploaded.\n\n" +
            "Files: the app does not ask for any storage permission. Your projects are saved inside the app's private storage, and other files are opened or exported only when you pick them yourself with the Android file picker.\n\n" +
            "Internet: used only when you install a Python package from the Package Manager, or when your own Python program connects online.",
            11f, R.color.text_secondary).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP))

        setContentView(ScrollView(this).apply { isFillViewport = true; setBackgroundColor(color(R.color.bg_main)); addView(root, FrameLayout.LayoutParams(MATCH, MATCH)) })
    }
}
