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
        // Google-hosted Maven Central mirror reduces transient 429 failures on shared CI runners.
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
            content {
                includeGroup("com.github.junrar")
                includeGroup("org.slf4j")
            }
        }
        mavenCentral()
        maven("https://jitpack.io")
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "TsubakiReaderNext"
include(":app")
