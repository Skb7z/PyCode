"""Run with:  python -m unittest discover -s tests/python   (pure CPython, no Android needed)."""
import json, os, queue, sys, threading, time, unittest
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))
import pycode_runner as r
import pycode_pkg as pkg

HERE = os.path.dirname(os.path.abspath(__file__))


class CB:
    def __init__(s): s.ev, s.q = [], queue.Queue()
    def out(s, k, t): s.ev.append(("out", k, t))
    def requestInput(s, p): return "Bob"
    def paused(s, j): s.q.put(json.loads(j))
    def finished(s, c, e, reason=""): s.ev.append(("fin", c, json.loads(e) if e else None))


def start(path, debug=False, bps=None):
    cb = CB()
    th = threading.Thread(target=r.run, args=(path, HERE, debug, json.dumps(bps or {}), HERE, 0, 0, False, cb))
    th.start()
    return cb, th


class RunnerTests(unittest.TestCase):
    def test_error_has_line_number(self):
        cb, th = start(os.path.join(HERE, "sample_prog.py")); th.join(10)
        fin = [e for e in cb.ev if e[0] == "fin"][0]
        self.assertEqual(fin[1], 1); self.assertEqual(fin[2]["type"], "ZeroDivisionError"); self.assertEqual(fin[2]["line"], 8)

    def test_debugger_breakpoint_and_step(self):
        p = os.path.join(HERE, "sample_prog.py")
        cb, th = start(p, True, {p: [6]})
        self.assertEqual(cb.q.get(timeout=5)["line"], 6)
        r.dbg_command("into"); self.assertEqual(cb.q.get(timeout=5)["line"], 2)
        r.dbg_command("continue"); th.join(10); self.assertFalse(th.is_alive())

    def test_stop_infinite_loop(self):
        p = os.path.join(HERE, "loop_tmp.py"); open(p, "w").write("while True:\n    pass\n")
        cb, th = start(p); time.sleep(0.4); r.stop(); th.join(5)
        self.assertFalse(th.is_alive()); self.assertEqual([e for e in cb.ev if e[0] == "fin"][0][1], -15); os.remove(p)

    def test_format_keeps_strings(self):
        self.assertEqual(r.format_code("x=1  \n\n\n\n\ndef f():\n\treturn 1"), "x=1\n\n\ndef f():\n    return 1\n")
        src = 's = """\n\tkeep tab  \n"""\n'
        self.assertIn("\tkeep tab  ", r.format_code(src))


class PkgTests(unittest.TestCase):
    def setUp(self): pkg._cfg.update(abi="arm64_v8a", api=34)
    def test_wheel_tags(self):
        self.assertEqual(pkg.wheel_kind("requests-2.32.0-py3-none-any.whl"), "pure")
        self.assertEqual(pkg.wheel_kind("numpy-2.2.0-cp313-cp313-android_24_arm64_v8a.whl"), "android")
        self.assertIsNone(pkg.wheel_kind("numpy-2.2.0-cp313-cp313-manylinux_2_17_x86_64.whl"))
        self.assertIsNone(pkg.wheel_kind("x-1-cp312-cp312-android_24_arm64_v8a.whl"))
    def test_specifiers(self):
        self.assertTrue(pkg.satisfies("2.1.0", ">=2.0,<3")); self.assertFalse(pkg.satisfies("3.1", ">=2.0,<3")); self.assertTrue(pkg.satisfies("1.4.2", "~=1.4"))


if __name__ == "__main__":
    unittest.main()
