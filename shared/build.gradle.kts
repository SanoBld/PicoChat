import java.util.Properties
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val appVersionName: String =
    providers.gradleProperty("versionName").orNull ?: versionProps.getProperty("VERSION_NAME")
val appVersionCode: Int =
    providers.gradleProperty("versionCode").orNull?.toInt() ?: versionProps.getProperty("VERSION_CODE").toInt()

// Version for every platform, written as a Kotlin file (used by AppInfo).
val buildInfoDir = layout.buildDirectory.dir("generated/buildinfo")
val generateBuildInfo = tasks.register("generateBuildInfo") {
    val name = appVersionName
    val code = appVersionCode
    val out = buildInfoDir
    inputs.property("versionName", name)
    inputs.property("versionCode", code)
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.resolve("com/picochat/app/util")
        dir.mkdirs()
        dir.resolve("BuildInfo.kt").writeText(
            "package com.picochat.app.util\n\n" +
                "object BuildInfo {\n" +
                "    const val VERSION_NAME = \"$name\"\n" +
                "    const val VERSION_CODE = $code\n" +
                "}\n",
        )
    }
}

/** Native library of sherpa-onnx for the computer that builds, like compose.desktop.currentOs. None for Windows on ARM. */
fun sherpaNative(): String? {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch").lowercase() in setOf("aarch64", "arm64")
    val target = when {
        "win" in os -> if (arm) return null else "win-x64"
        "mac" in os -> if (arm) "osx-aarch64" else "osx-x64"
        else -> if (arm) "linux-aarch64" else "linux-x64"
    }
    return "sherpa-onnx-native-lib-$target"
}

// Search index of the settings pages (task generateSettingsIndex).
apply(from = "settings-index.gradle.kts")

@OptIn(ExperimentalKotlinGradlePluginApi::class)
kotlin {
    // Default hierarchy (common > native > ios ...) plus our own group shared by Android and desktop:
    // it becomes the "jvmCommonMain" source set (JNI bridge to llama.cpp).
    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withJvm()
                withCompilations { it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.picochat.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        // Needed so that the Compose resources are packaged in the Android library.
        androidResources.enable = true
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
        // llama.cpp and sherpa-onnx through our own small C headers. The code itself is linked by the Xcode project.
        it.compilations.getByName("main").cinterops.create("pico") {
            definitionFile.set(file("src/nativeInterop/cinterop/pico.def"))
            includeDirs(rootProject.file("native"), rootProject.file("native/ios"))
        }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.work)
            implementation("com.k2fsa.sherpa:sherpa-onnx:${libs.versions.sherpa.get()}@aar") // offline voice
            implementation(libs.coroutines.android)
            implementation(libs.pdfbox.android)
        }

        commonMain { kotlin.srcDir(files(buildInfoDir).builtBy(generateBuildInfo)) }
        commonMain { kotlin.srcDir(files(layout.buildDirectory.dir("generated/settingsindex")).builtBy("generateSettingsIndex")) }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(libs.compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.datetime)
            implementation(libs.okio)
            implementation(libs.materialkolor)
            implementation(libs.datetime)
            // Material 3 Expressive shapes (RoundedPolygon, Morph)
            implementation(libs.androidx.graphics.shapes)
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
                implementation("com.k2fsa.sherpa:sherpa-onnx:${libs.versions.sherpa.get()}@jar") // offline voice
                sherpaNative()?.let { runtimeOnly("com.k2fsa.sherpa:$it:${libs.versions.sherpa.get()}@jar") }
                implementation(libs.coroutines.swing)
                implementation(libs.compose.backhandler) // Escape
                implementation(libs.pdfbox)
                implementation(libs.jna) // Windows: no sleep during a long answer
            }
        }
        // Android + desktop: the engine is named in code (see Http.kt), the CIO one is for device sync only
        named("jvmCommonMain") { dependencies { implementation(libs.ktor.okhttp) } }
        iosMain.dependencies {
            implementation(libs.ktor.darwin)
            implementation(libs.compose.backhandler) // swipe from the edge
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
            implementation(libs.ktor.mock)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "com.picochat.app.resources"
}

// Tests never touch the real data of the app on this computer
tasks.withType<Test>().configureEach {
    val data = layout.buildDirectory.dir("test-data").get().asFile.path
    environment("XDG_DATA_HOME", data)
    environment("APPDATA", data)
}
