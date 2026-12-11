# PyCode - Android Python IDE

Offline, local-first Python IDE for Android with a desktop-like experience (hardware keyboard + mouse, split editor/terminal, real debugger).
Kotlin app + Chaquopy 17.2 (bundled Python 3.13) + CodeMirror 6 in a local WebView + Room. MIT licensed, no account, no analytics.

## Build the APK (GitHub Actions, manual only)
1. Upload this whole folder to a GitHub repository.
2. GitHub -> **Actions** -> **Build PyCode APK** -> **Run workflow** (nothing runs automatically; the trigger is only `workflow_dispatch`).
3. Optional inputs: `bundle_packages` (e.g. `numpy,pandas` - bundled at build time through Chaquopy, the most reliable way to get native libraries) and `abis`.
4. Download the `PyCode-debug-apk` artifact and install the APK.

The workflow builds the CodeMirror bundle with Node (`editor-src`), then runs Gradle 8.9 on JDK 17 with Python 3.13 on the build machine (Chaquopy requirement).

### Local build
Android Studio (JDK 17) + Node 18+ + Python 3.13 on PATH. The Gradle task `buildEditorBundle` runs `npm install && npm run build` automatically when `app/src/main/assets/editor/bundle.js` is missing.

## Tests
* Python engine/debugger/formatter/package logic (pure CPython): `python -m unittest discover -s tests/python`
* Kotlin unit test: `gradle :app:testDebugUnitTest`

## Layout
`app/src/main/python` execution engine (`pycode_runner.py`, sys.settrace debugger) and package manager (`pycode_pkg.py`) |
`app/src/main/java/dev/pycode/app` Android code | `editor-src` CodeMirror 6 sources | `app/src/main/assets/editor` editor page.

## How things work (and their limits)
* **Run** executes in a background thread; `input()` uses the terminal input row; **Stop** injects an exception and only reports "stopped" after the Python thread has really ended. If it cannot stop (blocked native code) you can force-restart the app.
* **Debug mode** (Ctrl+Shift+R) uses `sys.settrace`: breakpoints, continue/pause/step over/into/out, real variables, call stack, watch expressions, current-line and error-line highlighting. Normal Run does not trace.
* **Files**: projects live in app-private storage; external files are opened/saved through the Android file picker (SAF), no storage permission. Python programs need real paths, so external files are copied to a cache folder to run, and "Open folder" imports a copy as a project.
* **Package manager** installs only wheels that match this device: pure-Python wheels from PyPI and Android wheels from the Chaquopy index (`CHAQUO` constant in `pycode_pkg.py`). Each install is import-tested and rolled back on failure. Packages without Android wheels (for example most TensorFlow versions) are reported as incompatible. Search is by exact package name (PyPI has no search API).
* **Autocomplete is case-sensitive** (typing `F` suggests `False`, not `for`).
* Running Python is **not a security sandbox**.

## Not implemented
Minimap, key-repeat / keyboard-layout settings, terminal color customization, live editing of external folders, a full Linux shell, source-level pausing inside native code.

## Known to verify on first build
This project was written without access to an Android SDK or the network, so it has not been compiled yet. The Python engine and its tests were run on desktop CPython. If the first Actions run reports a compile error, fix it from the log (usually a one-line change).
