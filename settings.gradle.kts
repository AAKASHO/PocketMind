pluginManagement {
    includeBuild("build-logic")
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
    ":androidApp",
    ":shared-app",
    ":core-common",
    ":core-model",
    ":core-database",
    ":core-designsystem",
    ":inference-api",
    ":inference-testing",
    ":inference-llamacpp",
    ":rag",
    ":ingest",
    ":modelmanager",
    ":platform",
    ":feature-library",
    ":feature-chat",
    ":feature-models",
    ":feature-benchmark",
    ":feature-settings",
)
