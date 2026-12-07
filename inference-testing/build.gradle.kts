plugins { id("pocketmind.kmp.library") }

// Fake engines and in-memory repositories for tests in other modules (commonTest dependency).
kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":inference-api"))
            api(project(":core-model"))
        }
    }
}
