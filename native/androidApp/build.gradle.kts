import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

android {
    namespace = "app.kinora.android"
    compileSdk = 36

    defaultConfig {
        // "app.kinora.next" installs NEXT TO the current Capacitor app (app.kinora.player) so both can be tried side by side.
        // When the native app is ready to replace it, change this to "app.kinora.player" and sign with the same key (updates then install over the old app).
        applicationId = "app.kinora.next"
        minSdk = 26
        targetSdk = 36
        versionName = providers.gradleProperty("kinora.versionName").get()
        versionCode = providers.gradleProperty("kinora.versionCode").get().toInt()
    }

    // The release key is supplied by CI through environment variables (never committed). Without them the build is signed with the debug key.
    val keystorePath = System.getenv("KINORA_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) {
            create("kinora") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KINORA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KINORA_KEY_ALIAS") ?: "kinora"
                keyPassword = System.getenv("KINORA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystorePath != null) signingConfigs.getByName("kinora") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs.useLegacyPackaging = false
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.activity.compose)
}
