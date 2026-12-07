plugins { id("pocketmind.kmp.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            api(project(":platform"))
        }
        androidMain.dependencies {
            implementation(libs.work.runtime.ktx)
            implementation(libs.koin.core)
        }
        commonTest.dependencies { implementation(project(":inference-testing")) }
    }
}
