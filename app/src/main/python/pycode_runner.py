"""PyCode execution engine: runs a script, captures I/O, supports real debugging via sys.settrace."""
import builtins
import ctypes
import importlib
import inspect
import io
import json
import os
import sys
import threading
import time
import traceback
import ast

HERE = os.path.abspath(__file__)


class PyCodeStop(BaseException):
    """Injected into the running thread to stop a program (BaseException so user code does not swallow it)."""


_state = {"running": False, "tid": None, "stopping": False, "reason": None, "dbg": None}
_lock = threading.Lock()


class _Limit:
    def __init__(self, n):
        self.left = n
        self.hit = False


class _Out(io.TextIOBase):
    def __init__(self, cb, kind, limit):
        self.cb, self.kind, self.limit = cb, kind, limit

    def writable(self):
        return True

    def isatty(self):
        return False

    @property
    def encoding(self):
        return "utf-8"

    def write(self, s):
        if not isinstance(s, str):
            s = str(s)
        if not s:
            return 0
        lim = self.limit
        if lim.left is not None:
            if lim.hit:
                raise PyCodeStop()
            lim.left -= len(s)
            if lim.left < 0:
                lim.hit = True
                _state["reason"] = "output limit"
                self.cb.out("info", "\n[PyCode] Output limit reached - program stopped.\n")
                raise PyCodeStop()
        self.cb.out(self.kind, s)
        return len(s)

    def flush(self):
        pass


class _In(io.TextIOBase):
    def __init__(self, cb):
        self.cb = cb

    def readable(self):
        return True

    def readline(self, size=-1):
        line = self.cb.requestInput("")
        if line is None:
            if _state["stopping"]:
                raise PyCodeStop()
            return ""
        return line + "\n"

    def read(self, size=-1):
        parts = []
        while True:
            ln = self.readline()
            if not ln:
                break
            parts.append(ln)
        return "".join(parts)


def _srepr(v, n=200):
    try:
        r = repr(v)
    except Exception as e:  # noqa
        r = "<repr failed: %s>" % type(e).__name__
    return r if len(r) <= n else r[:n] + "..."


def _is_user_file(fn, root):
    return bool(root) and fn.startswith(root) and "site-packages" not in fn


class Debugger:
    """Real line tracer. Pauses on breakpoints / steps; exposes variables, call stack and watches."""

    def __init__(self, cb, root, bps, stop_on_entry):
        self.cb, self.root = cb, root
        self.bps = set()
        self.set_breakpoints(bps)
        self.cv = threading.Condition()
        self.cmd = None
        self.mode = "into" if stop_on_entry else "continue"
        self.stopframe = None
        self.watches = []
        self.cur = None
        self.paused = False

    def set_breakpoints(self, bps):
        self.bps = {(f, int(n)) for f, lines in bps.items() for n in lines}

    # --- trace functions
    def trace(self, frame, event, arg):
        if event == "call" and _is_user_file(frame.f_code.co_filename, self.root):
            return self._local
        return None

    def _is_descendant(self, frame, anc):
        f = frame
        while f is not None:
            if f is anc:
                return True
            f = f.f_back
        return False

    def _should_stop(self, frame):
        if (frame.f_code.co_filename, frame.f_lineno) in self.bps:
            return True
        m = self.mode
        if m == "into":
            return True
        if m in ("over", "out"):
            if self.stopframe is None:
                return False
            return frame is self.stopframe or not self._is_descendant(frame, self.stopframe)
        return False

    def _local(self, frame, event, arg):
        if event == "line" and self._should_stop(frame):
            self._pause(frame)
        return self._local

    def _pause(self, frame):
        self.cur = frame
        self.paused = True
        try:
            self.cb.paused(json.dumps(self.snapshot(frame)))
            with self.cv:
                self.cmd = None
                while self.cmd is None:
                    self.cv.wait(0.2)
                cmd = self.cmd
        finally:
            self.paused = False
            self.cur = None
        if cmd == "stop":
            raise PyCodeStop()
        self.mode = cmd
        if cmd == "over":
            self.stopframe = frame
        elif cmd == "out":
            self.stopframe = frame.f_back
            if self.stopframe is None:
                self.mode = "continue"
        else:
            self.stopframe = None

    # --- commands from the UI thread
    def command(self, cmd):
        with self.cv:
            if cmd == "pause" and not self.paused:
                self.mode, self.stopframe = "into", None
                return
            self.cmd = cmd
            self.cv.notify_all()

    # --- inspection (only real values)
    def variables(self, frame):
        out = []
        try:
            items = list(frame.f_locals.items())
        except Exception:
            items = []
        for k, v in items:
            if k.startswith("__") and k.endswith("__"):
                continue
            if inspect.ismodule(v) and frame.f_code.co_name == "<module>":
                continue
            out.append({"name": k, "type": type(v).__name__, "value": _srepr(v)})
        return out

    def stack(self, frame):
        out, f = [], frame
        while f is not None:
            if _is_user_file(f.f_code.co_filename, self.root):
                out.append({"name": f.f_code.co_name, "file": f.f_code.co_filename, "line": f.f_lineno})
            f = f.f_back
        return out

    def eval_watches(self, frame):
        res = []
        for expr in self.watches:
            try:
                val = eval(expr, frame.f_globals, frame.f_locals)  # user-requested expression
                res.append({"expr": expr, "value": _srepr(val), "type": type(val).__name__})
            except Exception as e:  # noqa
                res.append({"expr": expr, "value": "<%s: %s>" % (type(e).__name__, e), "type": "error"})
        return res

    def snapshot(self, frame):
        return {"file": frame.f_code.co_filename, "line": frame.f_lineno, "vars": self.variables(frame),
                "stack": self.stack(frame), "watch": self.eval_watches(frame)}


def _error_info(e, root):
    te = traceback.TracebackException.from_exception(e)
    frames = []
    for fs in te.stack:
        if fs.filename == HERE or "pycode_runner" in fs.filename:
            continue
        frames.append({"file": fs.filename, "line": fs.lineno, "name": fs.name, "text": fs.line or ""})
    if isinstance(e, SyntaxError) and e.filename and e.lineno:
        frames.append({"file": e.filename, "line": e.lineno, "name": "<syntax>", "text": (e.text or "").rstrip("\n")})
    user = [f for f in frames if _is_user_file(f["file"], root)]
    last = (user or frames or [None])[-1]
    return {"type": type(e).__name__, "message": str(e), "frames": frames,
            "file": last["file"] if last else "", "line": last["line"] if last else 0}


def run(path, cwd, debug, bps_json, root, out_limit_bytes, time_limit_s, stop_on_entry, cb):
    with _lock:
        if _state["running"]:
            cb.finished(-1, json.dumps({"type": "RuntimeError", "message": "A program is already running", "frames": [], "file": "", "line": 0}), "")
            return
        _state.update(running=True, tid=threading.get_ident(), stopping=False, reason=None, dbg=None)
    old = (sys.stdout, sys.stderr, sys.stdin, builtins.input, list(sys.argv), os.getcwd(), list(sys.path))
    lim = _Limit(out_limit_bytes if out_limit_bytes and out_limit_bytes > 0 else None)
    sys.stdout, sys.stderr, sys.stdin = _Out(cb, "stdout", lim), _Out(cb, "stderr", lim), _In(cb)

    def _input(prompt=""):
        sys.stdout.write(str(prompt))
        line = cb.requestInput(str(prompt))
        if line is None:
            if _state["stopping"]:
                raise PyCodeStop()
            raise EOFError("EOF when reading a line")
        return line

    builtins.input = _input
    code_, err, timer = 0, None, None
    try:
        os.chdir(cwd)
        sys.path.insert(0, os.path.dirname(path))
        sys.argv = [path]
        with open(path, "rb") as f:
            data = f.read()
        if b"\x00" in data[:8192]:
            raise ValueError("This file looks binary, not Python source code")
        compiled = compile(data.decode("utf-8"), path, "exec")
        g = {"__name__": "__main__", "__file__": path, "__builtins__": builtins, "__doc__": None}
        if time_limit_s and time_limit_s > 0:
            def _tl():
                _state["reason"] = "time limit"
                cb.out("info", "\n[PyCode] Time limit reached - stopping program.\n")
                stop("time limit")
            timer = threading.Timer(time_limit_s, _tl)
            timer.daemon = True
            timer.start()
        if debug:
            dbg = Debugger(cb, root, json.loads(bps_json or "{}"), stop_on_entry)
            _state["dbg"] = dbg
            sys.settrace(dbg.trace)
        exec(compiled, g)
    except SystemExit as e:
        c = e.code
        if c is None:
            code_ = 0
        elif isinstance(c, int):
            code_ = c
        else:
            sys.stderr.write(str(c) + "\n")
            code_ = 1
    except PyCodeStop:
        code_ = -15
    except BaseException as e:  # noqa
        code_ = 1
        err = _error_info(e, root)
    finally:
        sys.settrace(None)
        if timer:
            timer.cancel()
        sys.stdout, sys.stderr, sys.stdin, builtins.input = old[0], old[1], old[2], old[3]
        sys.argv = old[4]
        try:
            os.chdir(old[5])
        except Exception:  # noqa
            pass
        sys.path[:] = old[6]
        with _lock:
            reason = _state["reason"]
            _state.update(running=False, tid=None, stopping=False, dbg=None)
    cb.finished(code_, json.dumps(err) if err else "", reason or "")


def stop(reason="user"):
    with _lock:
        if not _state["running"]:
            return False
        _state["stopping"] = True
        if reason:
            _state["reason"] = _state["reason"] or reason
        dbg, tid = _state["dbg"], _state["tid"]
    if dbg:
        dbg.command("stop")

    def injector():
        while True:
            with _lock:
                if not _state["running"] or _state["tid"] != tid:
                    return
                ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(tid), ctypes.py_object(PyCodeStop))
            time.sleep(0.5)

    threading.Thread(target=injector, daemon=True).start()
    return True


def is_running():
    return _state["running"]


def dbg_command(cmd):
    d = _state.get("dbg")
    if d:
        d.command(cmd)
        return True
    return False


def set_breakpoints(bps_json):
    d = _state.get("dbg")
    if d:
        d.set_breakpoints(json.loads(bps_json))


def set_watches(watch_json):
    """Store watch expressions; if paused, return freshly evaluated results (JSON)."""
    d = _state.get("dbg")
    if not d:
        return "[]"
    d.watches = json.loads(watch_json)
    fr = d.cur
    return json.dumps(d.eval_watches(fr) if fr is not None else [])


# ------------------------------------------------------------------ editor helpers
_DENY = {"antigravity", "this", "idlelib", "tkinter", "turtle", "turtledemo", "__main__", "pydoc_data", "lib2to3",
         "test", "_pyrepl", "ensurepip", "venv", "pip", "setuptools"}


def module_names():
    names = {n for n in sys.stdlib_module_names if not n.startswith("_") and n not in _DENY}
    try:
        import pkgutil
        for m in pkgutil.iter_modules():
            if not m.name.startswith("_") and m.name not in _DENY:
                names.add(m.name)
    except Exception:  # noqa
        pass
    return json.dumps(sorted(names))


def module_members(mod):
    if mod.split(".")[0] in _DENY:
        return "[]"
    try:
        m = importlib.import_module(mod)
    except BaseException:  # noqa
        return "[]"
    out = []
    for n in dir(m):
        if n.startswith("_"):
            continue
        try:
            v = getattr(m, n)
        except Exception:  # noqa
            continue
        kind = "class" if inspect.isclass(v) else "module" if inspect.ismodule(v) else "function" if callable(v) else "variable"
        out.append([n, kind])
    return json.dumps(out[:400])


def format_code(text):
    """Conservative formatter: trailing whitespace, tab indents -> 4 spaces, <=2 blank lines, final newline.
    Only applied if the resulting code has an identical AST (so strings are never altered)."""
    def light(t):
        return "\n".join(l.rstrip() for l in t.replace("\r\n", "\n").split("\n")).rstrip("\n") + "\n"

    def full(t):
        out, blank = [], 0
        for l in t.replace("\r\n", "\n").split("\n"):
            s = l.lstrip("\t ")
            l = (l[: len(l) - len(s)].replace("\t", "    ") + s).rstrip()
            if not l:
                blank += 1
                if blank > 2:
                    continue
            else:
                blank = 0
            out.append(l)
        while out and out[-1] == "":
            out.pop()
        return "\n".join(out) + "\n"

    try:
        ref = ast.dump(ast.parse(text))
    except SyntaxError:
        return light(text)  # cannot verify strings; only trim trailing whitespace
    for cand in (full(text), light(text)):
        try:
            if ast.dump(ast.parse(cand)) == ref:
                return cand
        except SyntaxError:
            pass
    return text


def python_info():
    import platform
    return json.dumps({"version": sys.version.split()[0], "impl": platform.python_implementation(), "machine": platform.machine(),
                       "prefix": sys.prefix})
