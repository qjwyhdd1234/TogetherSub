import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

val localPropertiesFile = rootProject.file("local.properties")
val localProperties = Properties().apply {
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use(::load)
    }
}
fun escapeBuildConfigString(raw: String): String =
    raw.replace("\\", "\\\\").replace("\"", "\\\"")

val defaultSiliconFlowKey = (
    localProperties.getProperty("SILICONFLOW_API_KEY")
        ?: System.getenv("SILICONFLOW_API_KEY")
        ?: ""
    )

val defaultApiBaseUrl = (project.findProperty("togethersubApiBaseUrl") as? String)
    ?.takeIf { it.isNotBlank() } ?: "https://api.siliconflow.cn/v1"
val defaultApiModel = (project.findProperty("togethersubApiModel") as? String)
    ?.takeIf { it.isNotBlank() } ?: "tencent/Hunyuan-MT-7B"
val defaultApiKey = (project.findProperty("togethersubApiKey") as? String)
    ?: defaultSiliconFlowKey
val defaultVisionBaseUrl = (project.findProperty("togethersubVisionBaseUrl") as? String)
    ?.takeIf { it.isNotBlank() } ?: "https://api.openai.com/v1"
val defaultVisionModel = (project.findProperty("togethersubVisionModel") as? String)
    ?.takeIf { it.isNotBlank() } ?: "gpt-4o-mini"
val defaultVisionKey = (project.findProperty("togethersubVisionApiKey") as? String) ?: ""
val privatePresetTag = (project.findProperty("togethersubPresetTag") as? String) ?: ""

android {
    namespace = "com.togethersub.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.togethersub.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.0.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "DEFAULT_API_BASE_URL", "\"${escapeBuildConfigString(defaultApiBaseUrl)}\"")
        buildConfigField("String", "DEFAULT_API_MODEL", "\"${escapeBuildConfigString(defaultApiModel)}\"")
        buildConfigField("String", "DEFAULT_API_KEY", "\"${escapeBuildConfigString(defaultApiKey)}\"")
        buildConfigField("String", "DEFAULT_VISION_API_BASE_URL", "\"${escapeBuildConfigString(defaultVisionBaseUrl)}\"")
        buildConfigField("String", "DEFAULT_VISION_MODEL", "\"${escapeBuildConfigString(defaultVisionModel)}\"")
        buildConfigField("String", "DEFAULT_VISION_API_KEY", "\"${escapeBuildConfigString(defaultVisionKey)}\"")
        buildConfigField("String", "PRIVATE_PRESET_TAG", "\"${escapeBuildConfigString(privatePresetTag)}\"")

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.play.services)

    // Offline OCR (PaddleOCR PP-OCRv5 Mobile via ONNX Runtime + ML Kit & Tesseract fallback)
    implementation(libs.onnxruntime.android)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.tesseract4android)

    // Offline Language Detection & Translation (Chinese <-> English <-> Russian)
    implementation(libs.mlkit.language.id)
    implementation(libs.mlkit.translate)

    testImplementation(libs.junit)
    testImplementation(libs.onnxruntime.jvm)
}
