package dev.pycode.app

import android.content.Context
import dev.pycode.app.data.Prefs
import dev.pycode.app.data.ProjectMeta
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Local-first storage: projects, scratch files, backups and recovery copies all live in app-private storage. */
class Workspace(val ctx: Context) {
    val projectsDir = File(ctx.filesDir, "projects").apply { mkdirs() }
    val scratchDir = File(ctx.filesDir, "scratch").apply { mkdirs() }
    val backupDir = File(ctx.filesDir, "backups").apply { mkdirs() }
    val recoveryDir = File(ctx.filesDir, "recovery").apply { mkdirs() }
    val runDir = File(ctx.cacheDir, "run").apply { mkdirs() }
    private val db get() = Prefs.db()

    fun safeName(s: String) = s.trim().replace(Regex("[\\\\/:*?\"<>|\u0000]"), "_").trimStart('.').ifEmpty { "untitled" }

    fun projectNames(): List<String> = projectsDir.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    fun project(name: String) = File(projectsDir, name)

    fun createProject(raw: String): File {
        var name = safeName(raw); var i = 2
        while (project(name).exists()) name = safeName(raw) + "_" + i++
        val d = project(name).apply { mkdirs() }
        File(d, "main.py").writeText("def main():\n    print(\"Hello from PyCode!\")\n\n\nif __name__ == \"__main__\":\n    main()\n")
        File(d, "README.md").writeText("# $name\n\nA PyCode project.\n")
        File(d, "requirements.txt").writeText("")
        File(d, "assets").mkdirs(); File(d, "modules").mkdirs()
        val now = System.currentTimeMillis()
        db.projects().put(ProjectMeta(name, "main.py", now, now))
        return d
    }
    fun entryOf(name: String): String = db.projects().get(name)?.entry ?: "main.py"
    fun setEntry(name: String, rel: String) {
        val m = db.projects().get(name) ?: ProjectMeta(name, rel, System.currentTimeMillis(), System.currentTimeMillis())
        db.projects().put(m.copy(entry = rel))
    }
    fun touchProject(name: String) {
        val m = db.projects().get(name) ?: ProjectMeta(name, "main.py", System.currentTimeMillis(), 0)
        db.projects().put(m.copy(lastOpened = System.currentTimeMillis()))
    }
    fun renameProject(old: String, raw: String): Boolean {
        val n = safeName(raw); val dst = project(n)
        if (dst.exists() || !project(old).renameTo(dst)) return false
        val m = db.projects().get(old); db.projects().remove(old)
        db.projects().put((m ?: ProjectMeta(n, "main.py", System.currentTimeMillis(), System.currentTimeMillis())).copy(name = n))
        return true
    }
    fun deleteProject(name: String) {
        backup(project(name)); project(name).deleteRecursively(); db.projects().remove(name)
    }
    fun projectOf(f: File): String? {
        val rel = f.absoluteFile.relativeToOrNull(projectsDir.absoluteFile) ?: return null
        val first = rel.path.split(File.separator).firstOrNull() ?: return null
        return if (first.isNotEmpty() && first != "..") first else null
    }

    fun newScratch(): File {
        var i = 1
        while (File(scratchDir, "untitled-$i.py").exists()) i++
        return File(scratchDir, "untitled-$i.py").apply { writeText("") }
    }

    /** Copy before a destructive operation (overwrite / delete). Keeps the 40 newest. */
    fun backup(f: File) {
        if (!Prefs.bool("backupOnOverwrite", true) || !f.exists()) return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dst = File(backupDir, "$stamp-${f.name}${if (f.isDirectory) ".zip" else ""}")
        try {
            if (f.isDirectory) dst.outputStream().use { zipDir(f, it) } else f.copyTo(dst, overwrite = true)
        } catch (_: Exception) { }
        backupDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(40)?.forEach { it.deleteRecursively() }
    }

    /** Atomic save: write to a temp file in the same folder, then rename over the target. */
    fun atomicWrite(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, ".${f.name}.pycode-tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) {
            java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun zipDir(dir: File, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { z ->
            dir.walkTopDown().forEach { f ->
                val rel = f.relativeTo(dir.parentFile ?: dir).path.replace(File.separatorChar, '/')
                if (f.isDirectory) { if (f != dir) z.putNextEntry(ZipEntry("$rel/")).also { z.closeEntry() } }
                else if (!f.name.endsWith(".pycode-tmp")) { z.putNextEntry(ZipEntry(rel)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
            }
        }
    }

    /** Extracts a ZIP into a new project folder (zip-slip safe). Returns the project folder. */
    fun importZip(input: InputStream, suggested: String): File {
        var name = safeName(suggested.removeSuffix(".zip")); var i = 2
        while (project(name).exists()) name = safeName(suggested.removeSuffix(".zip")) + "_" + i++
        val dest = project(name).apply { mkdirs() }
        val canon = dest.canonicalPath
        val entries = ArrayList<Pair<String, ByteArray?>>()
        ZipInputStream(input.buffered()).use { z ->
            var e = z.nextEntry
            while (e != null) { entries += e.name to (if (e.isDirectory) null else z.readBytes()); e = z.nextEntry }
        }
        // if everything sits in one top-level folder, strip it
        val tops = entries.map { it.first.substringBefore('/') }.toSet()
        val strip = if (tops.size == 1 && entries.any { it.first.contains('/') }) tops.first() + "/" else ""
        for ((n0, data) in entries) {
            val n = n0.removePrefix(strip); if (n.isEmpty()) continue
            val t = File(dest, n)
            if (!t.canonicalPath.startsWith(canon)) continue
            if (data == null) t.mkdirs() else { t.parentFile?.mkdirs(); t.writeBytes(data) }
        }
        val now = System.currentTimeMillis()
        db.projects().put(ProjectMeta(name, if (File(dest, "main.py").exists()) "main.py" else "", now, now))
        return dest
    }

    fun copyTree(src: File, dst: File) { src.copyRecursively(dst, overwrite = false) }

    fun uniqueSibling(f: File, suffix: String = "_copy"): File {
        val base = f.nameWithoutExtension; val ext = if (f.extension.isEmpty() || f.isDirectory) "" else "." + f.extension
        var c = File(f.parentFile, "$base$suffix$ext"); var i = 2
        while (c.exists()) c = File(f.parentFile, "$base$suffix$i$ext").also { i++ }
        return c
    }

    fun searchProject(dir: File, q: String, limit: Int = 200): List<Triple<File, Int, String>> {
        val out = ArrayList<Triple<File, Int, String>>()
        dir.walkTopDown().filter { it.isFile && it.length() < 2_000_000 }.forEach { f ->
            if (out.size >= limit) return@forEach
            try {
                f.useLines { lines -> lines.forEachIndexed { i, l -> if (out.size < limit && l.contains(q, ignoreCase = true)) out += Triple(f, i + 1, l.trim().take(120)) } }
            } catch (_: Exception) { }
        }
        return out
    }
}
