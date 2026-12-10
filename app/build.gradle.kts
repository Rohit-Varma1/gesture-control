plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.rohitvarma.gesturecontrol"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rohitvarma.gesturecontrol"
        minSdk = 26
        targetSdk = 36
        versionCode = 745
        versionName = "0.39.36-dev"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The in-app update check reads this release feed. Pass
        // -PgestureControlUpdateManifestUrl=http://127.0.0.1:<port>/<file>.json (with
        // `adb reverse`) only for a local test build; that alone also allows cleartext traffic.
        val updateManifestUrl = (project.findProperty("gestureControlUpdateManifestUrl") as String?)
            ?: "https://rohit-downloads.pages.dev/gesture-control-latest.json"
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")
        manifestPlaceholders["usesCleartextTraffic"] = updateManifestUrl.startsWith("http://").toString()
    }

    signingConfigs {
        getByName("debug") {
            System.getenv("ANDROID_DEBUG_KEYSTORE_PATH")?.let {
                storeFile = file(it)
            }
        }
    }

    buildTypes {
        // The phone builds (local and CI) keep the "debug" name, signing key and pipeline, but are
        // not debuggable: Android then runs and pre-compiles the app's code fully optimised
        // instead of keeping it JIT-only for a debugger, which made every panel and animation
        // slower and the first open after a night idle stutter. Profiling still works (see
        // <profileable> in the manifest); attach a debugger by setting this back to true locally.
        getByName("debug") {
            isDebuggable = false
        }
    }

    buildFeatures {
        aidl = true
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        baseline = file("lint-baseline.xml")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.16.0")
    // Settings → Backup's QR codes: ZXing makes them and reads saved pictures, ML Kit (its model
    // comes from Play services) reads them through CameraX's camera.
    implementation("com.google.zxing:core:3.5.4")
    implementation("com.google.android.gms:play-services-mlkit-barcode-scanning:18.3.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // Quick Controls' Watch tile talks to Gesture Control's watch helper (the :wear module).
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    // Play Services Wearable still pulls Fragment 1.1.0.
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    compileOnly(project(":system-api-stubs"))

    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}
