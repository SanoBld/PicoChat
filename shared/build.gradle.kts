import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Set in settings.gradle.kts: false when the Android SDK is not available.
val androidEnabled = gradle.extra["picoAndroid"] as Boolean
if (androidEnabled) apply(plugin = "com.android.library")

@OptIn(ExperimentalKotlinGradlePluginApi::class)
kotlin {
    // Default hierarchy (common > native > ios ...) plus our own group shared by Android and desktop:
    // it becomes the "jvmCommonMain" source set (JNI bridge to llama.cpp).
    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withJvm()
                withAndroidTarget()
            }
        }
    }

    if (androidEnabled) {
        androidTarget {
            compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
        }
    }
    jvm("desktop")
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        if (androidEnabled) {
            named("androidMain") {
                dependencies {
                    implementation(libs.androidx.activity.compose)
                    implementation(libs.androidx.core.ktx)
                    implementation(libs.androidx.work)
                    implementation(libs.coroutines.android)
                    implementation(libs.pdfbox.android)
                }
            }
        }

        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.okio)
            implementation(libs.materialkolor)
            implementation(libs.datetime)
            implementation(libs.ktor.core)
            // Device sync: a small WebSocket server + client and a UDP beacon, all encrypted
            implementation(libs.ktor.cio)
            implementation(libs.ktor.websockets)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
            implementation(libs.ktor.network)
            implementation(libs.cryptography.core)
            implementation(libs.cryptography.provider)
            // "Open" and "save as" dialogs
            implementation(libs.filekit)
            implementation(libs.coil.compose)
            implementation(libs.coil.svg)
            implementation(libs.coil.network)
        }
        named("desktopMain") {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.coroutines.swing)
                implementation(libs.pdfbox)
            }
        }
        // Android + desktop: the engine is named in code (see Http.kt), the CIO one is for device sync only
        named("jvmCommonMain") { dependencies { implementation(libs.ktor.okhttp) } }
        iosMain.dependencies { implementation(libs.ktor.darwin) }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
            implementation(libs.ktor.mock)
        }
    }
}

if (androidEnabled) {
    extensions.configure<com.android.build.api.dsl.LibraryExtension>("android") {
        namespace = "com.picochat.shared"
        compileSdk = 36
        defaultConfig { minSdk = 26 }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "com.picochat.app.resources"
}
