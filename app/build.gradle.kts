plugins {
    id("com.android.application")
}
android {
    namespace = "org.geckoos"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "org.geckoos"
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.7"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { buildConfig = false }
    signingConfigs {
        // A fixed key lets a new APK install over the old one.
        System.getenv("KEYSTORE_FILE")?.let { path ->
            getByName("debug") { storeFile = file(path) }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139")
}
