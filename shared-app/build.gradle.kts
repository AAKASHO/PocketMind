plugins { id("pocketmind.kmp.compose") }

kotlin {
    if (providers.gradleProperty("pocketmind.ios").orNull == "true") {
        listOf(iosArm64(), iosSimulatorArm64()).forEach {
            it.binaries.framework {
                baseName = "PocketMindKit"
                isStatic = true
                // Swift implements platform.LiveProgress (Live Activity bridge), so its types must be visible.
                export(project(":platform"))
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            listOf(
                ":core-common", ":core-model", ":core-database", ":core-designsystem", ":platform",
                ":inference-api", ":inference-llamacpp", ":rag", ":ingest", ":modelmanager",
                ":feature-library", ":feature-chat", ":feature-models", ":feature-benchmark", ":feature-settings",
            ).forEach { api(project(it)) }
        }
        commonTest.dependencies { implementation(project(":inference-testing")) }
        androidMain.dependencies {
            implementation(libs.koin.android)
            implementation(libs.work.runtime.ktx)
        }
    }
}
