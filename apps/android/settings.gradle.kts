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
    }
}

rootProject.name = "nextbus-android"

// kernel → rules only, pure Kotlin. data → SQLite + operator APIs, plain JVM. app → Android.
include(":kernel", ":data", ":app")
