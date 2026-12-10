plugins { id("pocketmind.kmp.compose") }

kotlin {
    sourceSets.commonMain.dependencies { implementation(libs.compose.resources) }
}
