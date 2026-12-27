import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
}

// 2.0.0 style only: jpackage needs MAJOR.MINOR.PATCH with MAJOR >= 1
val appVersion = providers.gradleProperty("kinora.versionName").get().substringBefore('-')

compose.desktop {
    application {
        mainClass = "app.kinora.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Dkinora.version=$appVersion", "-Djava.net.useSystemProxies=true")

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Kinora"
            packageVersion = appVersion
            vendor = "Kinora"
            description = "Kinora"
            modules("java.net.http", "jdk.unsupported", "java.sql", "jdk.httpserver", "jdk.crypto.ec")
            // libmpv-2.dll (LGPL build) goes in resources/windows-x64 and is shipped as a SEPARATE, replaceable file next to the app (see docs/LICENSES.md)
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            windows {
                menuGroup = "Kinora"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "6f1c1f9e-5f3a-4c0e-9d57-2b6f1b7a9c41"
                val ico = project.file("icons/kinora.ico") // made by native/tools/prepare_assets.py
                if (ico.exists()) iconFile.set(ico)
            }
        }
    }
}
