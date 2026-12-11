package dev.pycode.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import dev.pycode.app.data.Prefs

class OnboardingActivity : AppCompatActivity() {

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)

        val root = FrameLayout(this).apply {
            // deep black with a soft green glow behind the logo
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#05080C"), Color.parseColor("#000000"))).apply {}
        }
        val glow = View(this).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(260).toFloat()
                colors = intArrayOf(Color.parseColor("#2635D6A0"), Color.parseColor("#0035D6A0"))
                shape = GradientDrawable.OVAL
            }
        }
        root.addView(glow, FrameLayout.LayoutParams(dp(520), dp(520), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(70) })

        val col = linear(this).apply { gravity = Gravity.CENTER_HORIZONTAL; pad(28, 0, 28, 22) }

        col.addView(View(this), lp(MATCH, 0, 1f))

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.pycode_mark); scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0f; scaleX = 0.85f; scaleY = 0.85f
        }
        col.addView(logo, lp(dp(150), dp(150)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val start = Button(this).apply {
            text = "Start"; textSize = 17f; isAllCaps = false; letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#04120D"))
            stateListAnimator = null; elevation = dp(6).toFloat()
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.parseColor("#35D6A0"), Color.parseColor("#2FB8E6"))).apply { cornerRadius = dp(30).toFloat() }
            alpha = 0f; translationY = dp(14).toFloat()
            setOnClickListener {
                Prefs.set("onboarded", true)
                startActivity(Intent(this@OnboardingActivity, MainActivity::class.java)); finish()
            }
        }
        col.addView(start, lp(MATCH, dp(58)).apply { topMargin = dp(56); leftMargin = dp(12); rightMargin = dp(12) })

        col.addView(View(this), lp(MATCH, 0, 1.5f))

        // "By continuing you accept the Privacy Policy" - the last two words are a link to its own page
        val full = "By continuing you accept the Privacy Policy"
        val link = "Privacy Policy"
        val sp = SpannableString(full)
        val st = full.indexOf(link)
        sp.setSpan(object : ClickableSpan() {
            override fun onClick(w: View) { startActivity(Intent(this@OnboardingActivity, PrivacyActivity::class.java)) }
            override fun updateDrawState(ds: TextPaint) { ds.color = Color.parseColor("#35D6A0"); ds.isUnderlineText = true }
        }, st, st + link.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        col.addView(TextView(this).apply {
            text = sp; textSize = 12f; setTextColor(color(R.color.text_secondary)); gravity = Gravity.CENTER
            movementMethod = LinkMovementMethod.getInstance(); highlightColor = Color.TRANSPARENT; pad(0, 10, 0, 10)
        }, lp(MATCH, WRAP))

        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)

        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(700).start()
        start.animate().alpha(1f).translationY(0f).setStartDelay(250).setDuration(600).start()
    }
}
