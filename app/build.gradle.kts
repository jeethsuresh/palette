plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val releaseStore = System.getenv("RELEASE_KEYSTORE")
if (gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }) {
    require(listOf(releaseStore, System.getenv("RELEASE_STORE_PASSWORD"), System.getenv("RELEASE_KEY_ALIAS"), System.getenv("RELEASE_KEY_PASSWORD")).all { !it.isNullOrBlank() }) {
        "Release builds require Palette's permanent signing identity. See ANDROID_RELEASES.md."
    }
    require(System.getenv("RELEASE_KEY_ALIAS") == "palette-release") { "Preserve Palette's permanent signing alias." }
}
android {
    namespace = "cool.gravitas.palette"
    compileSdk = 35
    defaultConfig {
        applicationId = "cool.gravitas.palette"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
        create("permanentRelease") {
            storeFile = releaseStore?.let { file(it) }
            storePassword = System.getenv("RELEASE_STORE_PASSWORD")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        }
    }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("permanentRelease") } }
    packaging { jniLibs.useLegacyPackaging = true }
    lint { abortOnError = true; disable += "MissingTranslation" }
}
dependencies {
    implementation(project(":studio-ui"))
    implementation(project(":keyboard"))
    implementation(project(":media-core"))
    implementation(project(":feature-stickers"))
    implementation(project(":feature-sounds"))
    implementation(project(":media-playback"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation("androidx.core:core-ktx:1.16.0")
    androidTestImplementation(project(":keyboard-media"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    testImplementation("junit:junit:4.13.2")
}
