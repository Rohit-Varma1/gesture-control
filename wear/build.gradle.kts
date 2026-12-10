plugins {
    id("com.android.application")
}

// Gesture Control's watch helper (2026-10-14): Quick Controls' Watch tile asks it, over the
// phone's Bluetooth link, to bring the watch onto Wi-Fi with wireless debugging on and to say
// where. It shares the phone app's package name and signing key, as the Wearable Data Layer needs.
android {
    namespace = "com.rohitvarma.gesturecontrol.wear"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rohitvarma.gesturecontrol"
        minSdk = 30
        targetSdk = 36
        versionCode = 12
        versionName = "0.1.11-dev"
    }

    signingConfigs {
        getByName("debug") {
            System.getenv("ANDROID_DEBUG_KEYSTORE_PATH")?.let {
                storeFile = file(it)
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isDebuggable = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    // Play Services Wearable still pulls Fragment 1.1.0.
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
}
