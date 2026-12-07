plugins { id("pocketmind.kmp.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core-common"))
            api(project(":core-model"))
            api(libs.kotlinx.io.core)
        }
        androidMain.dependencies { implementation(libs.androidx.core.ktx) }
    }
}
