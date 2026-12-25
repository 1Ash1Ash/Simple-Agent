pluginManagement { repositories { google(); mavenCentral(); maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "Spiegel" }; gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral(); maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "Spiegel" } }
}
rootProject.name = "Simple-Agent"
include(":app")
