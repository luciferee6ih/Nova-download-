pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's mirror of Maven Central: repo1 rate-limits the large Robolectric jars.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { content { includeGroup("org.robolectric") } }
        mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("com.github.TeamNewPipe.NewPipeExtractor"); includeGroup("com.github.TeamNewPipe") } }
    }
}
rootProject.name = "Nova"
include(":app")
