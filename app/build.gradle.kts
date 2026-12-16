// App module build file.
// WHAT: Android + Kotlin settings for the AnyPhone app.
// WHY:  minSdk 23 (Android 6). Newer features are used only behind Build.VERSION.SDK_INT checks.
//       compile/target 34 is a stable, well-known level; the app installs and runs on newer Android too.
// [OWNER] no dependencies{} block: only the Android SDK and the Kotlin standard library that the Kotlin plugin adds itself.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.anyapps.phone"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.anyapps.phone"
        minSdk = 23
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0-stage1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
