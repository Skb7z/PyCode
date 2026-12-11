package dev.pycode.app

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class PrivacyActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }

        // top bar with a back button
        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); pad(6, 0, 16, 0) }
        bar.addView(TextView(this).apply {
            text = "←"; textSize = 24f; setTextColor(color(R.color.text)); gravity = Gravity.CENTER; isClickable = true
            setOnClickListener { finish() }
        }, lp(dp(52), dp(52)))
        bar.addView(label(this, "Privacy Policy", 18f).apply { setTypeface(typeface, Typeface.BOLD) })
        root.addView(bar, lp(MATCH, dp(52)))

        val col = linear(this).apply { pad(20, 18, 20, 32) }
        fun head(t: String) = col.addView(label(this, t, 16f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD); pad(0, 20, 0, 6) })
        fun body(t: String) = col.addView(label(this, t, 14f, R.color.text_secondary).apply { setLineSpacing(dp(3).toFloat(), 1f) })

        col.addView(label(this, "PyCode respects your privacy. This page explains, in plain words, what the app does with your data and why it needs the few permissions it uses.", 14f, R.color.text).apply { setLineSpacing(dp(3).toFloat(), 1f) })

        head("1. Your data stays on your phone")
        body("PyCode is an offline Python editor and runner. Your code, projects and program output are stored only on your device. We do not collect, track, analyse, sell or upload any of it. There are no accounts, no ads and no analytics.")

        head("2. Permissions the app uses")
        body("Internet (INTERNET): the only permission PyCode requests. It is used when you open the Package Manager (to show package versions and sizes), when you install a package, and when a Python program that you run connects to the internet itself. PyCode never uses it in the background.")
        body("\nStorage / files: PyCode does NOT request any storage, photos, contacts, camera, microphone, location or notification permission.")

        head("3. How files are handled")
        body("Your projects are kept inside the app's private storage. If you open a file from somewhere else, or export or save a file outside the app, it happens only through the Android file picker, and only for the files you select yourself. PyCode cannot see any other file on your device.")

        head("4. Python programs you run")
        body("Code that you write or run is executed on your device. A program can read and write the files inside its project folder, and can use the internet if the code asks for it. Only run code that you trust.")

        head("5. Optional packages")
        body("Packages are downloaded from PyPI / Chaquopy only when you tap Install. Nothing is downloaded automatically.")

        head("6. Data removal")
        body("Because nothing is sent to us, there is nothing to delete on our side. Clearing the app's data or uninstalling PyCode removes all projects and settings from your device.")

        head("7. Changes")
        body("If this policy ever changes it will be updated here inside the app.")

        root.addView(ScrollView(this).apply { addView(col) }, lp(MATCH, 0, 1f))
        setContentView(root)
    }
}
