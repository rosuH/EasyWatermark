buildscript {
    repositories {
        // See ../settings.gradle.kts. The Plugin Portal redirects kotlin-dsl's dependencies to Maven Central.
        if (System.getenv("GITHUB_ACTIONS") != null) maven("https://maven-central.storage-download.googleapis.com/maven2")
    }
}
plugins {
    `kotlin-dsl`
}
repositories {
    google()
    if (System.getenv("GITHUB_ACTIONS") != null) maven("https://maven-central.storage-download.googleapis.com/maven2")
    mavenCentral()
}