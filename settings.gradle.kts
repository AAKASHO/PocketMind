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
rootProject.name = "PocketMind"
include(
    ":app",
    ":core-common",
    ":core-model",
    ":core-database",
    ":core-designsystem",
    ":inference-api",
    ":inference-llamacpp",
    ":rag",
    ":ingest",
    ":modelmanager",
    ":feature-library",
    ":feature-chat",
    ":feature-models",
    ":feature-benchmark",
    ":feature-settings",
)
