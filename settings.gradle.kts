pluginManagement {
    repositories {
        // Maven Central first: nothing here needs a Google-hosted runtime artifact.
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "MyMemos"
include(":app")
