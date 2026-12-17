pluginManagement {
    repositories {
        google()
        mavenCentral()
        // The plugin portal redirects these Spotless dependencies back to Central.
        // Fall back to Google's Central mirror only for the verified versions.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content {
                includeVersion("com.diffplug.durian", "durian-core", "1.2.0")
                includeVersion("com.diffplug.durian", "durian-io", "1.2.0")
                includeVersion("com.diffplug.durian", "durian-collect", "1.2.0")
                includeVersion("org.eclipse.jgit", "org.eclipse.jgit", "6.7.0.202309050840-r")
                includeVersion("com.diffplug.spotless", "spotless-lib", "2.45.0")
                includeVersion("com.diffplug.spotless", "spotless-lib-extra", "2.45.0")
            }
        }
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "8.7.3"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "voboost-agents"

include(":stubs:launcher")
include(":stubs:launcher-nxp")
include(":stubs:settings")
include(":stubs:systemservice")
include(":stubs:vehiclesettings")
include(":stubs:settings-oem")
include(":stubs:ime-oem")
include(":stubs:extra-oem")
