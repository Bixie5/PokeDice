plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pokedice.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pokedice.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // The game logic (core/, data/) is plain Kotlin shared with the desktop tests; the screens (web/)
    // and the Pokedex data (assets/) are bundled as app assets.
    sourceSets {
        getByName("main") {
            java.srcDirs("src/main/java", "../core", "../data")
            assets.srcDirs("../assets", "../web")
        }
    }
}
