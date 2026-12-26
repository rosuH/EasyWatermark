// On GitHub Actions a mirror comes before Maven Central: Central answers 429 to shared runner IPs,
// and Gradle does not try the next repository after a 429.
pluginManagement {
    repositories {
        google()
        if (System.getenv("GITHUB_ACTIONS") != null) {
            maven("https://maven-central.storage-download.googleapis.com/maven2")
            gradlePluginPortal() // the only host of foojay-resolver; Central would be asked first otherwise
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        if (System.getenv("GITHUB_ACTIONS") != null) maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

include(":app")
include(":shared")
include(":desktopApp")
include(":cmonet")
include(":baseBenchmarks")
include(":macrobenchmark")
