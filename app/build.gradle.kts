import java.net.URI
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val publicAiUrl = providers.gradleProperty("boardNoteAiUrl").getOrElse("").trim().trimEnd('/').let { address ->
    if (address.isEmpty()) return@let ""
    val uri = URI(address)
    require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
        uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
        "boardNoteAiUrl must be a complete HTTPS base address"
    }
    uri.toASCIIString()
}
val circlesUrl = providers.gradleProperty("boardNoteCirclesUrl").getOrElse("").trim().trimEnd('/').let { address ->
    if (address.isEmpty()) return@let ""
    val uri = URI(address)
    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null)
    uri.toASCIIString()
}
val releaseKeystore = providers.environmentVariable("BOARDNOTE_APK_KEYSTORE").orNull

android {
    namespace = "com.justcolaboy.boardnote"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.justcolaboy.boardnote"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "CIRCLES_URL", "\"$circlesUrl\"")
        buildConfigField("String", "PUBLIC_AI_URL", "\"$publicAiUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    val releaseSigning = releaseKeystore?.let { path ->
        val password = providers.environmentVariable("BOARDNOTE_APK_SIGNING_PASSWORD").orNull
        require(!password.isNullOrBlank()) { "The BoardNote release keystore password is missing" }
        require(file(path).isFile) { "The BoardNote release keystore does not exist" }
        val host = URI(publicAiUrl).host.orEmpty()
        require(!host.equals("fcapp.run", true) && !host.endsWith(".fcapp.run", true)) {
            "The signed release needs a production domain"
        }
        signingConfigs.create("boardNoteRelease") {
            storeFile = file(path)
            storeType = "PKCS12"
            storePassword = password
            keyAlias = "boardnote-release"
            keyPassword = password
        }
    }

    buildTypes {
        release {
            signingConfig = releaseSigning
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += setOf("**/libggml*.so", "**/libllama*.so", "**/libnoteai.so")
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    androidResources { noCompress += listOf("onnx") }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.exifinterface)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.onnxruntime.android)
    implementation("org.opencv:opencv:4.12.0")
    implementation(files("libs/Clipper-6.4.2.jar"))

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
