package dev.pycode.app

import android.content.Context
import android.os.Build
import com.chaquo.python.Python
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Public class (not anonymous) so that Python can call its methods through Chaquopy. */
class PkgCallback(private val onLog: (String) -> Unit, private val onProgress: (Int) -> Unit) {
    fun log(s: String) = onLog(s)
    fun progress(p: Int) = onProgress(p)
}

object Pkg {
    private val mod get() = Python.getInstance().getModule("pycode_pkg")
    lateinit var dir: File
    val abi: String get() = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "pypackages")
        mod.callAttr("init", dir.absolutePath, abi, Build.VERSION.SDK_INT)
    }
    fun installed(): JSONArray = JSONArray(mod.callAttr("installed").toString())
    fun info(name: String): JSONObject = JSONObject(mod.callAttr("info", name).toString())
    fun install(spec: String, cb: PkgCallback): JSONObject = JSONObject(mod.callAttr("install", spec, cb).toString())
    fun uninstall(name: String): JSONObject = JSONObject(mod.callAttr("uninstall", name).toString())
    fun updates(cb: PkgCallback): JSONArray = JSONArray(mod.callAttr("updates", cb).toString())
    fun storage(): Long = if (::dir.isInitialized) dirSize(dir) else 0L

    /** Curated browse list. Availability is NOT assumed: each entry is checked live via info(). */
    val catalog = listOf(
        "numpy" to "Scientific computing", "pandas" to "Data analysis", "requests" to "HTTP for humans",
        "matplotlib" to "Plotting and visualization", "pillow" to "Imaging library", "beautifulsoup4" to "HTML/XML parsing",
        "pyyaml" to "YAML parser", "sympy" to "Symbolic math", "flask" to "Web micro-framework", "rich" to "Rich terminal text",
        "click" to "CLI toolkit", "nltk" to "Natural language toolkit", "tqdm" to "Progress bars", "jinja2" to "Templating engine",
        "tabulate" to "Pretty tables",
        // native packages: only shown as installable when an Android build exists for this Python version
        "opencv-python" to "Computer vision (OpenCV)", "scipy" to "Scientific algorithms", "scikit-learn" to "Machine learning",
    )
}
