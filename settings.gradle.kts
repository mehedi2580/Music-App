pluginManagement {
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
        maven("https://jitpack.io")
        // Vendored Direct USB DAC library (GPL-3.0-only, johnneerdael/usbdac v0.2.6).
        exclusiveContent {
            forRepository {
                maven { url = uri(rootDir.resolve("third_party/maven")) }
            }
            filter {
                includeGroup("dev.usbdac")
            }
        }
    }
}

rootProject.name = "Music"
include(":app")
