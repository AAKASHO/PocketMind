plugins { id("pocketmind.kmp.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core-common"))
            api(project(":inference-api"))
        }
    }
}
