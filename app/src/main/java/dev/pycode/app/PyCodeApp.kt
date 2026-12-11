package dev.pycode.app

import android.app.Application
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import dev.pycode.app.data.Prefs

class PyCodeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        Prefs.init(this)
        Pkg.init(this)
    }
}
