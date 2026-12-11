plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
    // Chaquopy 17.2.0: Python 3.10-3.14, AGP 7.3-9.2, minSdk 24 (see chaquo.com/chaquopy/doc/current/versions.html)
    id("com.chaquo.python") version "17.2.0" apply false
}
