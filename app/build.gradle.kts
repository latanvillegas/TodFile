plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.example"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.aistudio.todfiles.kxtmvr"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val usePreviewIdentity = (findProperty("previewIdentity")?.toString()?.toBoolean() == true) ||
        System.getenv("TODFILES_PREVIEW_IDENTITY").equals("true", ignoreCase = true)

    val aiStudioKeystore = file("${rootDir}/debug.keystore")
    val ciPreviewKeystorePath = System.getenv("TODFILES_PREVIEW_KEYSTORE_PATH")
    val ciPreviewStorePassword = System.getenv("TODFILES_PREVIEW_STORE_PASSWORD")
    val ciPreviewKeyAlias = System.getenv("TODFILES_PREVIEW_KEY_ALIAS")
    val ciPreviewKeyPassword = System.getenv("TODFILES_PREVIEW_KEY_PASSWORD")
    val hasCiPreviewSigning = !ciPreviewKeystorePath.isNullOrBlank() &&
        file(ciPreviewKeystorePath).exists() &&
        !ciPreviewStorePassword.isNullOrBlank() &&
        !ciPreviewKeyAlias.isNullOrBlank() &&
        !ciPreviewKeyPassword.isNullOrBlank()

    signingConfigs {
        if (aiStudioKeystore.exists()) {
            getByName("debug") {
                storeFile = aiStudioKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (hasCiPreviewSigning) {
            create("previewCi") {
                storeFile = file(ciPreviewKeystorePath!!)
                storePassword = ciPreviewStorePassword
                keyAlias = ciPreviewKeyAlias
                keyPassword = ciPreviewKeyPassword
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            if (usePreviewIdentity) {
                applicationIdSuffix = ".preview"
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = when {
                hasCiPreviewSigning -> signingConfigs.getByName("previewCi")
                !usePreviewIdentity && aiStudioKeystore.exists() -> signingConfigs.getByName("debug")
                else -> null
            }
        }
        debug {
            if (aiStudioKeystore.exists()) {
                signingConfig = signingConfigs.getByName("debug")
            }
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
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.commons.compress)
    implementation(libs.tukaani.xz)
    implementation(libs.junrar)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
