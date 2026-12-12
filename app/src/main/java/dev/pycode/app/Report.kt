package dev.pycode.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.pm.PackageInfoCompat

/** "Report a problem": opens the email app with the app name, version and device info already filled in. */
object Report {
    const val EMAIL = "colophon.support@gmail.com"

    fun send(ctx: Context) {
        val pi = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0) } catch (_: Exception) { null }
        val name = ctx.applicationInfo.loadLabel(ctx.packageManager).toString()
        val ver = pi?.versionName ?: "unknown"
        val build = pi?.let { PackageInfoCompat.getLongVersionCode(it).toString() } ?: "?"
        val body = "App: $name\n" +
            "Version: $ver (build $build)\n\n" +
            "What went wrong? Please describe the problem below.\n" +
            "(You can attach a screenshot in your email app.)\n\n\n\n" +
            "---- Device info (please keep) ----\n" +
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "CPU: ${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}\n"
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, "[$name $ver] Problem report")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        try { ctx.startActivity(i) } catch (_: Exception) {
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("email", EMAIL))
            Toast.makeText(ctx, "No email app found. Address copied: $EMAIL", Toast.LENGTH_LONG).show()
        }
    }
}
