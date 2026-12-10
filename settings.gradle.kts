pluginManagement {
    resolutionStrategy {
        eachPlugin {
            when (requested.id.id) {
                "org.jetbrains.kotlin.plugin.compose" -> requested.version?.let {
                    useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$it")
                }
            }
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "GestureControl"
include(":app")
include(":wear")
include(":system-api-stubs")

// Separate local test receiver; never included in the Gesture Control APK.
include(":tap-probe")
