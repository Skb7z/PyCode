plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.chaquo.python")
}

android {
    namespace = "dev.pycode.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.pycode.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        ndk {
            val abis = (project.findProperty("pycode.abis") as String?) ?: "arm64-v8a"
            abiFilters += abis.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

chaquopy {
    defaultConfig {
        version = "3.13"
        val bundle = ((project.findProperty("pycode.bundle") as String?) ?: "")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (bundle.isNotEmpty()) {
            pip { bundle.forEach { install(it) } }
        }
    }
}

// Builds the CodeMirror 6 bundle (editor-src -> assets/editor/bundle.js) when it is missing. Needs Node.js 18+.
val editorBundle = tasks.register<Exec>("buildEditorBundle") {
    workingDir = file("../editor-src")
    val cmd = "npm install --no-audit --no-fund && npm run build"
    if (System.getProperty("os.name").lowercase().contains("windows")) {
        commandLine("cmd", "/c", cmd)
    } else {
        commandLine("sh", "-c", cmd)
    }
    onlyIf { !file("src/main/assets/editor/bundle.js").exists() }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(editorBundle) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    testImplementation("junit:junit:4.13.2")
}
