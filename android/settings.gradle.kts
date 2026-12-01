pluginManagement {
    repositories {
        google()
        // Mirror Maven Central to avoid transient HTTP 429 responses in CI runners.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Mirror Maven Central to avoid transient HTTP 429 responses in CI runners.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        // Tesseract4Android: local Cyrillic OCR fallback (Russian).
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "LandsOfJailAssistant"
include(":app")
