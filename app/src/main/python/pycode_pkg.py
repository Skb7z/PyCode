"""PyCode package manager.

Installs ONLY wheels that are really compatible with this device:
  * pure-Python wheels from PyPI (py3-none-any ...)
  * Android wheels from the Chaquopy repository (cp313, android_<api>_<abi>)
After extracting, the package is import-tested; on failure it is rolled back and reported as failed.
Everything here runs only when the user taps a button (no background network traffic).
"""
import hashlib
import importlib
import importlib.metadata as md
import json
import os
import re
import shutil
import sys
import threading
import urllib.error
import urllib.request
import zipfile
from urllib.parse import urljoin

PYPI = "https://pypi.org/pypi/"
CHAQUO = "https://chaquo.com/pypi-13.1/"  # Chaquopy's wheel index (Python 3.13 / Android); change if Chaquopy moves it
_cfg = {"dir": None, "abi": "arm64_v8a", "api": 24}
# Several installs may run at once (downloads in parallel); extraction + import-test are serialised by this lock.
_lock = threading.RLock()
_active = [0]


def init(user_dir, abi, api):
    _cfg.update(dir=user_dir, abi=abi.replace("-", "_"), api=int(api))
    os.makedirs(user_dir, exist_ok=True)
    os.makedirs(os.path.join(user_dir, ".cache"), exist_ok=True)
    if user_dir not in sys.path:
        sys.path.append(user_dir)
    importlib.invalidate_caches()


def norm(n):
    return re.sub(r"[-_.]+", "-", n).lower()


def _get(url, timeout=30):
    req = urllib.request.Request(url, headers={"User-Agent": "PyCode/1.0"})
    return urllib.request.urlopen(req, timeout=timeout)


def vkey(v):
    nums = [int(x) for x in re.findall(r"\d+", re.split(r"[a-zA-Z+]", v, 1)[0])]
    return tuple(nums + [0] * (6 - len(nums)))


def is_pre(v):
    return bool(re.search(r"[a-zA-Z]", v)) and not re.search(r"\.post\d*$", v)


def satisfies(ver, spec):
    if not spec:
        return True
    spec = spec.strip("() ")
    for m in re.finditer(r"(===|==|!=|>=|<=|~=|>|<)\s*([\w.*+!-]+)", spec):
        op, rhs = m.group(1), m.group(2)
        a = vkey(ver)
        if rhs.endswith(".*"):
            pre = vkey(rhs[:-2])[: len(rhs[:-2].split("."))]
            ok = a[: len(pre)] == pre
            if (op == "==" and not ok) or (op == "!=" and ok):
                return False
            continue
        b = vkey(rhs)
        if op in ("==", "===") and a != b: return False
        if op == "!=" and a == b: return False
        if op == ">=" and not a >= b: return False
        if op == "<=" and not a <= b: return False
        if op == ">" and not a > b: return False
        if op == "<" and not a < b: return False
        if op == "~=":
            n = max(len(re.findall(r"\d+", rhs)) - 1, 1)
            if not (a >= b and a[:n] == b[:n]): return False
    return True


# --------------------------------------------------------------------------- wheels
def wheel_kind(fn):
    """'pure' | 'android' | None for a wheel filename on this device."""
    if not fn.endswith(".whl"):
        return None
    parts = fn[:-4].split("-")
    if len(parts) < 5:
        return None
    py, abi, plat = parts[-3], parts[-2], parts[-1]
    pys = py.split(".")
    if plat == "any":
        for t in pys:
            if t == "py3" or (t.startswith("py3") and t[3:].isdigit() and int(t[3:]) <= 13) or t == "cp313":
                return "pure"
        return None
    m = re.match(r"android_(\d+)_(\w+)$", plat)
    if m and m.group(2) == _cfg["abi"] and int(m.group(1)) <= _cfg["api"]:
        if "cp313" in pys and abi in ("cp313", "abi3", "none"):
            return "android"
        if abi == "abi3" and any(t.startswith("cp3") and t[3:].isdigit() and int(t[3:]) <= 13 for t in pys):
            return "android"
    return None


def _pypi_json(name):
    try:
        with _get(PYPI + name + "/json") as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise


def _chaquo_files(name):
    """[(version, filename, url, sha256)] from the Chaquopy index (empty if the package is not there)."""
    url = CHAQUO + norm(name) + "/"
    try:
        with _get(url) as r:
            html = r.read().decode("utf-8", "replace")
    except Exception:  # noqa
        return []
    out = []
    for m in re.finditer(r'href="([^"]+\.whl)(?:#sha256=([0-9a-f]+))?"', html):
        href = m.group(1)
        fn = href.split("/")[-1].split("#")[0]
        ver = fn[:-4].split("-")[1]
        out.append((ver, fn, urljoin(url, href), m.group(2) or ""))
    return out


def collect(name, pj=None):
    """version -> list of candidate files (only compatible wheels)."""
    res = {}
    pj = pj if pj is not None else _pypi_json(name)
    if pj:
        for ver, files in pj.get("releases", {}).items():
            for f in files:
                if f.get("yanked"):
                    continue
                k = wheel_kind(f["filename"])
                if k:
                    res.setdefault(ver, []).append({"kind": k, "filename": f["filename"], "url": f["url"], "size": f.get("size", 0),
                                                    "sha256": f.get("digests", {}).get("sha256", ""), "src": "PyPI"})
    for ver, fn, url, sha in _chaquo_files(name):
        k = wheel_kind(fn)
        if k:
            res.setdefault(ver, []).append({"kind": k, "filename": fn, "url": url, "size": 0, "sha256": sha, "src": "Chaquopy"})
    return res


def pick(files):
    files = sorted(files, key=lambda f: (f["kind"] != "android", f["src"] != "Chaquopy"))  # prefer Chaquopy android wheel
    return files[0] if files else None


def best(cands, spec=""):
    for ver in sorted(cands, key=vkey, reverse=True):
        if is_pre(ver) and any(not is_pre(v) for v in cands):
            continue
        if satisfies(ver, spec):
            f = pick(cands[ver])
            if f:
                return ver, f
    return None, None


# --------------------------------------------------------------------------- installed state
def _user_dist_dirs():
    d = _cfg["dir"]
    return [x for x in os.listdir(d) if x.endswith(".dist-info")] if d and os.path.isdir(d) else []


def installed():
    out, seen = [], set()
    ud = _cfg["dir"] or ""
    try:
        for dist in md.distributions():
            n = dist.metadata["Name"]
            if not n or norm(n) in seen:
                continue
            seen.add(norm(n))
            try:
                loc = str(dist.locate_file(""))
            except Exception:  # noqa
                loc = ""
            out.append({"name": n, "version": dist.version, "user": loc.startswith(ud) and bool(ud)})
    except Exception:  # noqa
        pass
    return json.dumps(sorted(out, key=lambda x: x["name"].lower()))


def installed_version(name):
    try:
        return md.version(name)
    except Exception:  # noqa
        return None


def info(name):
    """Compatibility + metadata for one package (network)."""
    name = name.strip()
    pj = _pypi_json(name)
    cands = collect(name, pj)
    ver, f = best(cands)
    meta = (pj or {}).get("info", {})
    r = {"name": (meta.get("name") or name), "summary": meta.get("summary") or "", "latest": meta.get("version") or "",
         "exists": bool(pj or cands), "installed": installed_version(name) or "", "compat": "none", "version": "", "size": 0, "source": "",
         "abi": _cfg["abi"], "api": _cfg["api"], "reason": ""}
    if ver:
        r.update(compat=f["kind"], version=ver, size=f.get("size", 0), source=f["src"])
        if meta.get("version") and vkey(meta["version"]) > vkey(ver):
            r["reason"] = "Newest release (%s) has no compatible wheel; %s is the newest installable version." % (meta["version"], ver)
    elif not (pj or cands):
        r["reason"] = "Package not found on PyPI."
    else:
        r["reason"] = ("No wheel for Android %s (API %d) / Python 3.13 on PyPI or the Chaquopy index. "
                       "Native packages must be prebuilt for Android; source-only or desktop-only wheels cannot be installed." % (_cfg["abi"], _cfg["api"]))
    return json.dumps(r)


# --------------------------------------------------------------------------- install / uninstall
def _download(f, cb):
    cache = os.path.join(_cfg["dir"], ".cache")
    dest = os.path.join(cache, f["filename"])
    cb.log("Downloading %s (%s)" % (f["filename"], f["src"]))
    h = hashlib.sha256()
    part = "%s.%d.part" % (dest, threading.get_ident())
    with _get(f["url"], 60) as r, open(part, "wb") as o:
        total = int(r.headers.get("Content-Length") or 0)
        got = 0
        while True:
            b = r.read(65536)
            if not b:
                break
            o.write(b)
            h.update(b)
            got += len(b)
            if total:
                cb.progress(min(99, int(got * 100 / total)))
    if f.get("sha256") and h.hexdigest() != f["sha256"]:
        os.remove(part)
        raise RuntimeError("Checksum mismatch for " + f["filename"])
    os.replace(part, dest)
    return dest


_ENV = None


def _env():
    class V(str):
        def _k(s, o): return vkey(str(s)), vkey(str(o))
        def __lt__(s, o): a, b = s._k(o); return a < b
        def __le__(s, o): a, b = s._k(o); return a <= b
        def __gt__(s, o): a, b = s._k(o); return a > b
        def __ge__(s, o): a, b = s._k(o); return a >= b
        def __eq__(s, o): return str(s) == str(o) if not re.match(r"^\d", str(o)) else s._k(o)[0] == s._k(o)[1]
        def __ne__(s, o): return not s.__eq__(o)
        __hash__ = str.__hash__
    return {"python_version": V("3.13"), "python_full_version": V("3.13.0"), "sys_platform": "linux", "platform_system": "Linux",
            "os_name": "posix", "platform_machine": "aarch64", "implementation_name": "cpython", "platform_python_implementation": "CPython",
            "platform_release": "", "platform_version": "", "extra": ""}


def wheel_requires(path):
    with zipfile.ZipFile(path) as z:
        mf = [n for n in z.namelist() if n.endswith(".dist-info/METADATA")]
        if not mf:
            return []
        text = z.read(mf[0]).decode("utf-8", "replace")
    reqs = []
    for line in text.splitlines():
        if line.startswith("Requires-Dist:"):
            spec = line.split(":", 1)[1].strip()
            body, _, marker = spec.partition(";")
            if marker.strip():
                if "extra" in marker:
                    continue
                try:
                    if not eval(marker.strip(), {"__builtins__": {}}, _env()):
                        continue
                except Exception:  # noqa
                    pass
            m = re.match(r"^([A-Za-z0-9._-]+)\s*(?:\[[^\]]*\])?\s*(.*)$", body.strip())
            if m:
                reqs.append((m.group(1), m.group(2)))
    return reqs


def _resolve(name, spec, plan, seen, cb, depth=0):
    k = norm(name)
    if k in seen:
        return
    seen.add(k)
    inst = installed_version(name)
    if inst and satisfies(inst, spec):
        cb.log("%s %s already installed" % (name, inst))
        return
    cb.log("Resolving %s %s" % (name, spec))
    ver, f = best(collect(name), spec)
    if not f:
        raise RuntimeError("No compatible wheel for %s %s (Android %s, Python 3.13). Not installed." % (name, spec, _cfg["abi"]))
    path = _download(f, cb)
    plan.append({"name": name, "version": ver, "path": path, "kind": f["kind"]})
    for dn, ds in wheel_requires(path):
        if depth < 12:
            _resolve(dn, ds, plan, seen, cb, depth + 1)


def _extract(path):
    d = _cfg["dir"]
    with zipfile.ZipFile(path) as z:
        for m in z.infolist():
            n = m.filename
            parts = n.split("/")
            if parts[0].endswith(".data"):
                if len(parts) > 2 and parts[1] in ("purelib", "platlib"):
                    n = "/".join(parts[2:])
                else:
                    continue
            target = os.path.realpath(os.path.join(d, n))
            if not target.startswith(os.path.realpath(d) + os.sep):
                raise RuntimeError("Unsafe path in wheel: " + m.filename)
            if m.is_dir():
                os.makedirs(target, exist_ok=True)
            else:
                os.makedirs(os.path.dirname(target), exist_ok=True)
                with z.open(m) as s, open(target, "wb") as o:
                    shutil.copyfileobj(s, o)
        # record files for the stripped .data layout
    importlib.invalidate_caches()


def _top_levels(dist_info):
    p = os.path.join(_cfg["dir"], dist_info, "top_level.txt")
    if os.path.exists(p):
        return [l.strip() for l in open(p) if l.strip() and not l.startswith("_")]
    return []


def uninstall(name):
    d = _cfg["dir"]
    key = norm(name)
    for di in _user_dist_dirs():
        if norm(di.rsplit("-", 1)[0]) == key:
            rec = os.path.join(d, di, "RECORD")
            if os.path.exists(rec):
                for line in open(rec, encoding="utf-8"):
                    rel = line.split(",")[0].strip()
                    if not rel or rel.startswith(".."):
                        continue
                    fp = os.path.join(d, rel)
                    if os.path.isfile(fp):
                        os.remove(fp)
            shutil.rmtree(os.path.join(d, di), ignore_errors=True)
            for root, dirs, files in os.walk(d, topdown=False):  # remove empty dirs
                if root != d and not os.listdir(root) and ".cache" not in root:
                    os.rmdir(root)
            importlib.invalidate_caches()
            return json.dumps({"ok": True, "message": "Uninstalled " + name})
    return json.dumps({"ok": False, "message": "%s is not a user-installed package (bundled packages cannot be removed)" % name})


def install(spec, cb):
    """Install `name[specifier]` plus dependencies. Result JSON: ok + message. Never reports success unless import test passes."""
    m = re.match(r"^\s*([A-Za-z0-9._-]+)\s*(?:\[[^\]]*\])?\s*(.*)$", spec)
    if not m:
        return json.dumps({"ok": False, "message": "Invalid package name"})
    name, sp = m.group(1), m.group(2)
    done = []
    with _lock:
        _active[0] += 1
    try:
        plan, seen = [], set()
        old = installed_version(name)
        if old and not sp:
            ud = {d["name"].lower() for d in json.loads(installed()) if d["user"]}
            if name.lower() in ud:
                uninstall(name)  # update path: replace only after the new wheel was downloaded below
        _resolve(name, sp, plan, seen, cb)
        if not plan:
            return json.dumps({"ok": True, "message": "%s is already installed" % name})
        for p in reversed(plan):  # dependencies first
            with _lock:  # one extraction at a time, so parallel installs never write the same files together
                if norm(p["name"]) != norm(name) and installed_version(p["name"]):
                    cb.log("%s already installed by another install" % p["name"])
                    continue
                cb.log("Installing %s %s" % (p["name"], p["version"]))
                before = set(_user_dist_dirs())
                _extract(p["path"])
                done.append(norm(p["name"]))
                new = [x for x in _user_dist_dirs() if x not in before]
                for di in new:
                    for top in _top_levels(di)[:1]:
                        cb.log("Import test: " + top)
                        try:
                            importlib.import_module(top)
                        except BaseException as e:  # noqa
                            for k in [k for k in sys.modules if k == top or k.startswith(top + ".")]:
                                del sys.modules[k]
                            raise RuntimeError("Installed files for %s but import failed (%s: %s). Rolled back." % (p["name"], type(e).__name__, e))
        cb.progress(100)
        return json.dumps({"ok": True, "message": "Installed " + ", ".join("%s %s" % (p["name"], p["version"]) for p in plan)})
    except BaseException as e:  # noqa
        for n in done:
            uninstall(n)
        return json.dumps({"ok": False, "message": str(e) or type(e).__name__})
    finally:
        with _lock:
            _active[0] -= 1
            if _active[0] <= 0:
                try:
                    shutil.rmtree(os.path.join(_cfg["dir"], ".cache"), ignore_errors=True)
                    os.makedirs(os.path.join(_cfg["dir"], ".cache"), exist_ok=True)
                except Exception:  # noqa
                    pass


def updates(cb):
    out = []
    for d in json.loads(installed()):
        if not d["user"]:
            continue
        try:
            ver, f = best(collect(d["name"]))
            if ver and vkey(ver) > vkey(d["version"]):
                out.append({"name": d["name"], "installed": d["version"], "latest": ver})
        except Exception as e:  # noqa
            cb.log("Update check failed for %s: %s" % (d["name"], e))
    return json.dumps(out)


def storage_bytes():
    total = 0
    for r, _, fs in os.walk(_cfg["dir"] or "."):
        for f in fs:
            try:
                total += os.path.getsize(os.path.join(r, f))
            except OSError:
                pass
    return total
