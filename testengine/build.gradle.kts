// A fake TTS engine for emulator testing only. Never shipped with Margin.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.margin.testengine"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "app.margin.testengine"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
