package dev.pycode.app

import android.os.Handler
import android.os.Looper
import com.chaquo.python.Python
import dev.pycode.app.data.Prefs
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue

class InputLine(val text: String?)

/** Public, named class: Python calls these methods through Chaquopy. Python invokes them from the runner thread. */
class RunnerCallback(private val ctl: ExecController) {
    fun out(kind: String, text: String) = ctl.onOut(kind, text)
    fun requestInput(prompt: String): String? = ctl.onRequestInput(prompt)
    fun paused(json: String) = ctl.onPaused(json)
    fun finished(code: Int, err: String, reason: String) = ctl.onFinished(code, err, reason)
}

/** Runs Python on a background thread (never on the UI thread) and relays output/input/debug events to the UI. */
class ExecController(private val listener: Listener) {
    interface Listener {
        fun onOut(kind: String, text: String); fun onInputRequest(prompt: String); fun onPaused(json: String)
        fun onFinished(code: Int, err: JSONObject?, reason: String, millis: Long); fun onStopStuck()
    }

    private val ui = Handler(Looper.getMainLooper())
    private val inputQ = LinkedBlockingQueue<InputLine>()
    private val exec = Executors.newSingleThreadExecutor()
    private val ctl = Executors.newCachedThreadPool()
    @Volatile var running = false; private set
    @Volatile var debugging = false; private set
    private var startedAt = 0L
    private val cb = RunnerCallback(this)
    private val runner get() = Python.getInstance().getModule("pycode_runner")

    fun start(file: File, cwd: File, root: File, debug: Boolean, bps: Map<String, List<Int>>) {
        if (running) return
        running = true; debugging = debug; inputQ.clear(); startedAt = System.currentTimeMillis()
        val bj = JSONObject().also { o -> bps.forEach { (k, v) -> o.put(k, org.json.JSONArray(v)) } }.toString()
        val outLimit = Prefs.int("outLimitKb", 2048).toLong() * 1024
        val timeLimit = Prefs.int("timeLimit", 0)
        exec.execute {
            try {
                runner.callAttr("run", file.absolutePath, cwd.absolutePath, debug, bj, root.absolutePath + File.separator, outLimit, timeLimit,
                    Prefs.bool("debugStopOnEntry", false), cb)
            } catch (t: Throwable) {
                ui.post { finish(-1, JSONObject().put("type", "InternalError").put("message", t.message ?: t.toString()).put("frames", org.json.JSONArray()).put("line", 0).put("file", ""), "") }
            }
        }
    }

    /** Request a stop. The caller must wait for onFinished before saying the program stopped. */
    fun stop() {
        if (!running) return
        inputQ.offer(InputLine(null))
        ctl.execute { try { runner.callAttr("stop", "user") } catch (_: Throwable) { } }
        ui.postDelayed({ if (running) listener.onStopStuck() }, 5000)
    }

    fun sendInput(line: String?) { inputQ.offer(InputLine(line)) }
    fun dbg(cmd: String) { ctl.execute { try { runner.callAttr("dbg_command", cmd) } catch (_: Throwable) { } } }
    fun setBreakpoints(bps: Map<String, List<Int>>) {
        val bj = JSONObject().also { o -> bps.forEach { (k, v) -> o.put(k, org.json.JSONArray(v)) } }.toString()
        ctl.execute { try { runner.callAttr("set_breakpoints", bj) } catch (_: Throwable) { } }
    }
    fun setWatches(list: List<String>, r: (String) -> Unit) {
        ctl.execute { val s = try { runner.callAttr("set_watches", org.json.JSONArray(list).toString()).toString() } catch (_: Throwable) { "[]" }; ui.post { r(s) } }
    }

    // ---- called from the Python thread
    internal fun onOut(kind: String, text: String) { ui.post { listener.onOut(kind, text) } }
    internal fun onRequestInput(prompt: String): String? {
        ui.post { listener.onInputRequest(prompt) }
        return inputQ.take().text
    }
    internal fun onPaused(json: String) { ui.post { listener.onPaused(json) } }
    internal fun onFinished(code: Int, err: String, reason: String) {
        val e = if (err.isNotEmpty()) JSONObject(err) else null
        ui.post { finish(code, e, reason) }
    }
    private fun finish(code: Int, err: JSONObject?, reason: String) {
        running = false; debugging = false
        listener.onFinished(code, err, reason, System.currentTimeMillis() - startedAt)
    }
}
