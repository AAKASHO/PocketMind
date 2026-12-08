plugins { id("pocketmind.kmp.compose") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core-designsystem"))
            implementation(project(":core-model"))
            implementation(project(":platform"))
            implementation(project(":rag"))
            implementation(project(":modelmanager"))
            implementation(project(":ingest"))
        }
        commonTest.dependencies { implementation(project(":inference-testing")) }
    }
}

kotlin {
    sourceSets {
        androidMain.dependencies { implementation(libs.androidx.activity.compose) }
    }
}
