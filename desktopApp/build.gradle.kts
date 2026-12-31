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

// The icon library weighs 38 MB and the app draws a few hundred of its thousands of icons: only those are packaged.
// An icon can only be used after an import that names it, so the imports are the list.
val allIcons: Configuration by configurations.creating { isTransitive = false }
dependencies { allIcons(compose.materialIconsExtended) }
val usedIcons = tasks.register<Jar>("usedIcons") {
    archiveBaseName = "used-icons"
    destinationDirectory = layout.buildDirectory.dir("icons")
    val sources = files(rootProject.file("shared/src"), file("src")).asFileTree.matching { include("**/*.kt") }
    inputs.files(sources).withPropertyName("sources").withPathSensitivity(PathSensitivity.RELATIVE)
    from(allIcons.elements.map { jars -> jars.map { zipTree(it) } })
    val folder = "androidx/compose/material/icons/"
    val names by lazy {
        val line = Regex("^import androidx\\.compose\\.material\\.icons\\.([\\w.]+\\.[\\w*]+)", RegexOption.MULTILINE)
        sources.files.flatMap { f -> line.findAll(f.readText()).map { it.groupValues[1].replace('.', '/') } }.toSet()
    }
    exclude { e ->
        !e.isDirectory && e.path.startsWith(folder) && e.path.endsWith("Kt.class") && e.path.removePrefix(folder).removeSuffix("Kt.class").let {
            it !in names && it.substringBeforeLast('/') + "/*" !in names
        }
    }
}
configurations.runtimeClasspath { exclude(group = "org.jetbrains.compose.material", module = "material-icons-extended-desktop") }
dependencies {
    runtimeOnly(files(usedIcons))
    runtimeOnly("org.jetbrains.compose.material:material-icons-core:1.7.3") // it came with the excluded module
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
            // The parts of Java the app needs (:desktopApp:suggestRuntimeModules lists the ones seen in the code). The last lines
            // are found by name when the app runs: dates in other languages, old encodings of web pages, the certificates of
            // Windows, screen readers, network names.
            modules(
                "java.instrument", "java.management", "java.naming", "java.net.http", "java.prefs", "java.sql", "java.xml",
                "jdk.management", "jdk.net", "jdk.security.auth", "jdk.unsupported", "jdk.zipfs",
                "jdk.accessibility", "jdk.charsets", "jdk.crypto.ec", "jdk.localedata", "jdk.naming.dns",
            )
            if (System.getProperty("os.name").startsWith("Windows")) modules("jdk.crypto.mscapi")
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
                    // "Open with > PicoChat" (never the default app) and picochat:// links
                    extraKeysRawXml = "<key>NSMicrophoneUsageDescription</key><string>Voice input for your messages.</string>" +
                        "<key>NSLocationUsageDescription</key><string>Optional: lets the AI use your location.</string>" +
                        "<key>NSLocationWhenInUseUsageDescription</key><string>Optional: lets the AI use your location.</string>" +
                        "<key>CFBundleDocumentTypes</key><array><dict><key>CFBundleTypeName</key><string>Document</string>" +
                        "<key>CFBundleTypeRole</key><string>Viewer</string><key>LSHandlerRank</key><string>Alternate</string>" +
                        "<key>CFBundleTypeExtensions</key><array><string>pdf</string><string>docx</string><string>xlsx</string><string>pptx</string><string>odt</string><string>ods</string><string>odp</string><string>txt</string><string>md</string><string>csv</string><string>json</string><string>png</string><string>jpg</string><string>jpeg</string><string>webp</string><string>gif</string></array></dict></array>" +
                        "<key>CFBundleURLTypes</key><array><dict><key>CFBundleURLName</key><string>com.picochat.app</string>" +
                        "<key>CFBundleURLSchemes</key><array><string>picochat</string></array></dict></array>"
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
