import java.time.Year
import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val appVersionName: String =
    providers.gradleProperty("versionName").orNull ?: versionProps.getProperty("VERSION_NAME")

// Plain x.y.z for the installers. macOS refuses a major version of 0: 0.1.0 -> 1.1.0 there.
val packageVersionName: String = appVersionName.substringBefore('-').let { v ->
    if (Regex("\\d+\\.\\d+\\.\\d+").matches(v)) v else "1.0.0"
}
val macVersionName: String =
    if (packageVersionName.startsWith("0.")) "1." + packageVersionName.substringAfter('.') else packageVersionName

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    // Title bar drawn with the app theme (Linux)
    implementation(libs.compose.material3)
    implementation(compose.materialIconsExtended)
    // Windows: colours the native title bar with the app theme (DWM)
    implementation(libs.jna)
}

compose.desktop {
    application {
        mainClass = "com.picochat.app.MainKt"
        // Lower idle memory: G1 hands unused heap back to the system (same settings as LastStats).
        jvmArgs += listOf(
            "-XX:+UseG1GC",
            "-XX:+UseStringDeduplication",
            "-XX:MinHeapFreeRatio=10",
            "-XX:MaxHeapFreeRatio=30",
            "-XX:G1PeriodicGCInterval=60000",
        )

        nativeDistributions {
            // Windows: the installer is made with Inno Setup (desktopApp/installer.iss), not jpackage
            targetFormats(TargetFormat.Dmg, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "PicoChat"
            packageVersion = packageVersionName
            description = "PicoChat - Private AI chat that runs 100% on your device"
            vendor = "SanoBld"
            copyright = "Copyright \u00A9 ${Year.now().value} SanoBld. Free software under the GNU GPL v3."
            licenseFile.set(rootProject.file("LICENSE"))
            includeAllModules = true
            // native-libs/<os>-<arch>/ holds libpicochat_llama (built by CI, see native/desktop)
            appResourcesRootDir.set(layout.projectDirectory.dir("native-libs"))

            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menuGroup = "PicoChat"
                // Same id as the Inno Setup installer (desktopApp/installer.iss)
                upgradeUuid = "45FD41E5-7804-4F29-B36C-5C8B95DDEA9E"
                shortcut = true
            }
            macOS {
                iconFile.set(project.file("icons/icon.icns"))
                bundleID = "com.picochat.app"
                packageName = "PicoChat"
                dockName = "PicoChat"
                appCategory = "public.app-category.productivity"
                packageVersion = macVersionName
                packageBuildVersion = macVersionName
                dmgPackageVersion = macVersionName
                minimumSystemVersion = "12.0"
                // macOS closes an app that opens the microphone without saying why
                infoPlist {
                    extraKeysRawXml = "<key>NSMicrophoneUsageDescription</key><string>Voice input for your messages.</string>"
                }
            }
            linux {
                iconFile.set(project.file("icons/icon.png"))
                packageName = "picochat"
                debMaintainer = "SanoBld"
                appCategory = "Utility"
                menuGroup = "Utility;Network;Chat;"
                shortcut = true
                rpmLicenseType = "GPL-3.0-or-later"
                appRelease = "1"
            }
        }
    }
}
