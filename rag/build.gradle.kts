plugins { id("pocketmind.kmp.library") }

kotlin {
    sourceSets {
        commonMain.dependencies { api(project(":core-model")) }
        commonTest.dependencies { implementation(project(":inference-testing")) }
    }
}
