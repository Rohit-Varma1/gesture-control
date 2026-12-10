plugins { id("com.android.application") }

android {
    namespace = "com.rohitvarma.gesturecontrol.tapprobe"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.rohitvarma.gesturecontrol.tapprobe"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0-local"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
