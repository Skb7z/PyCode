package dev.pycode.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File

/** Reads/writes either an app-private File or a Storage-Access-Framework Uri. */
object FileIo {
    fun read(ctx: Context, file: File?, uri: Uri?): String = when {
        file != null -> file.readText()
        uri != null -> ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        else -> ""
    }
    fun stamp(ctx: Context, file: File?, uri: Uri?): Long = when {
        file != null -> file.lastModified()
        uri != null -> try {
            ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
        } catch (_: Exception) { 0L }
        else -> 0L
    }
    fun size(ctx: Context, file: File?, uri: Uri?): Long = when {
        file != null -> file.length()
        uri != null -> try { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L } catch (_: Exception) { 0L }
        else -> 0L
    }
    fun name(ctx: Context, uri: Uri): String = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "file"
    } catch (_: Exception) { uri.lastPathSegment ?: "file" }
    fun writeUri(ctx: Context, uri: Uri, text: String) {
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("Cannot open for writing")
    }
}
