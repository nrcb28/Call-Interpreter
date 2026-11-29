import java.security.MessageDigest

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Experimental Nano SDK is isolated from the default build.
val strictOffline = providers.gradleProperty("strictOffline").map { it == "true" }.orElse(false).get()
val enableMlKit = providers.gradleProperty("enableMlKit").map { it != "false" }.orElse(true).get()
val enableVosk = providers.gradleProperty("enableVosk").map { it != "false" }.orElse(true).get()
val enableNano = providers.gradleProperty("enableNano").map { it == "true" }.orElse(false).get()
val enableWhisper = providers.gradleProperty("enableWhisper").map { it == "true" }.orElse(false).get()
val enableTelecom = providers.gradleProperty("enableTelecom").map { it == "true" }.orElse(false).get()
val enableWebRtc = providers.gradleProperty("enableWebRtc").map { it == "true" }.orElse(false).get()
val enablePocket = providers.gradleProperty("enablePocket").map { it == "true" }.orElse(false).get()
require(enableMlKit || !enableNano) { "Nano requires the ML Kit profile" }
require(!strictOffline || (!enableNano && !enableTelecom && !enableWebRtc)) { "Strict offline excludes Nano preparation and network call adapters" }
val sherpaAar = file("libs/sherpa-onnx-2.0.3.aar")
if (enablePocket) {
    require(sherpaAar.isFile) { "Obtain the verified sherpa-onnx 2.0.3 AAR; see docs/POCKET.md" }
    val sha = MessageDigest.getInstance("SHA-256").digest(sherpaAar.readBytes()).joinToString("") { "%02x".format(it) }
    require(sha == "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50") { "Sherpa AAR SHA-256 mismatch" }
}
android {
    if(strictOffline){
        sourceSets["debug"].manifest.srcFile("src/offline/AndroidManifest.xml")
        sourceSets["release"].manifest.srcFile("src/offline/AndroidManifest.xml")
    }
    sourceSets["main"].java.srcDir(if (enableMlKit) "src/mlkit/kotlin" else "src/noMlkit/kotlin")
    sourceSets["main"].java.srcDir(if (enableVosk) "src/vosk/kotlin" else "src/noVosk/kotlin")
    sourceSets["main"].java.srcDir(if (enablePocket) "src/pocket/kotlin" else "src/noPocket/kotlin")
    sourceSets["main"].java.srcDir(if (enableWebRtc) "src/webrtc/kotlin" else "src/noWebrtc/kotlin")
    sourceSets["main"].java.srcDir(if (enableTelecom) "src/telecom/kotlin" else "src/noTelecom/kotlin")
    sourceSets["main"].java.srcDir(if (enableWhisper) "src/whisper/kotlin" else "src/noWhisper/kotlin")
    if (enableWhisper) {
        ndkVersion = "28.2.13676358"
        externalNativeBuild {
            cmake { path = file("src/whisper/cpp/CMakeLists.txt"); version = "3.22.1" }
        }
        defaultConfig {
            externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static") } }
        }
    }
    sourceSets["main"].java.srcDir(if (enableNano) "src/nano/kotlin" else "src/noNano/kotlin")
    namespace = "com.callinterpreter"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.callinterpreter"
        minSdk = 29
        // The verified native runtimes support 16 KiB on these 64-bit ABIs.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        targetSdk = 35
        versionCode = 16
        versionName = if(!enableMlKit) "0.6.10-alpha-recovery" else if(strictOffline) "0.6.10-alpha-offline" else if(enableVosk) "0.6.10-alpha" else "0.6.10-alpha-lite"
        buildConfigField("boolean","STRICT_OFFLINE",strictOffline.toString())
        buildConfigField("boolean","MLKIT_INCLUDED",enableMlKit.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}
dependencies {
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
    implementation(project(":core"))
    constraints {
        implementation("com.google.guava:guava:33.8.0-android") {
            because("Resolve transitive Guava advisories GHSA-5mg8-w23w-74h3, GHSA-7g45-4rm6-3mm3 and GHSA-xxph-c9ww-hj94")
        }
    }
    if (enablePocket) implementation(files(sherpaAar))
    if (enableWebRtc) implementation("io.github.webrtc-sdk:android:150.7871.01")
    implementation("androidx.core:core-ktx:1.15.0")
    if (enableTelecom) implementation("androidx.core:core-telecom:1.0.0")
    if (enableNano) implementation("com.google.mlkit:genai-prompt:1.0.0-beta2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    if (enableVosk) {
        implementation("net.java.dev.jna:jna:5.18.1@aar")
        implementation("com.alphacephei:vosk-android:0.3.75@aar")
    }
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    if(enableMlKit){
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
        implementation("com.google.mlkit:translate:17.0.3")
        implementation("com.google.mlkit:language-id:17.0.6")
    }
}
