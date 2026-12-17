import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

dependencies {
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.components.resources)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(project.dependencies.platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.compose)
    implementation(libs.koin.compose.viewmodel)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.bouncycastle.bcprov)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.compose.ui.test)
}

tasks.withType<Test>().configureEach {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

compose.resources {
    publicResClass = false
    packageOfResClass = "com.minipass.resources"
}

compose.desktop {
    application {
        mainClass = "com.minipass.desktop.MainKt"
        jvmArgs += listOf("--enable-native-access=ALL-UNNAMED")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "MiniPass"
            packageVersion = "2.0.0"
            description = "Offline-first desktop password manager"
            vendor = "MiniPass"
            copyright = "Copyright (c) MiniPass Contributors"

            // Strictly minimal offline JRE modules (no java.sql, no java.net.http)
            modules("java.desktop", "java.logging", "jdk.crypto.ec")

            windows {
                upgradeUuid = "9f4f2b5a-8e34-4a91-b3d8-2f7b9e6c1a04"
                menu = true
                shortcut = true
                perUserInstall = false
                menuGroup = "MiniPass"
                iconFile.set(project.file("packaging/icons/icon.ico"))
            }

            macOS {
                bundleID = "com.minipass.desktop"
                iconFile.set(project.file("packaging/icons/icon.icns"))
            }

            linux {
                packageName = "minipass"
                menuGroup = "Utility"
                appCategory = "Utility"
                iconFile.set(project.file("packaging/icons/icon.png"))
            }
        }
    }
}
