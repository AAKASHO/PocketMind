plugins { id("pocketmind.kmp.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            // Flow and StateFlow are part of the public engine interfaces.
            api(libs.coroutines.core)
        }
    }
}
