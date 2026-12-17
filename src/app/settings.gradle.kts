pluginManagement {
    repositories {
        val google = google()
        mavenCentral()
        val portal = gradlePluginPortal()
        // Only Maven Central serves the pinned Kotlin Android marker POM.
        listOf(google, portal).forEach { repository ->
            repository.content {
                excludeVersion(
                    "org.jetbrains.kotlin.android",
                    "org.jetbrains.kotlin.android.gradle.plugin",
                    "2.0.21",
                )
            }
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "voboost-app"
