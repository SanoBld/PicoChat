pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // sherpa-onnx (offline voice) is only published on its GitHub releases page.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download") {
                    patternLayout {
                        artifact("v[revision]/[artifact]-v[revision].[ext]") // desktop jars
                        artifact("v[revision]/[artifact]-[revision].[ext]") // Android aar
                    }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("com.k2fsa.sherpa") }
        }
    }
}
rootProject.name = "PicoChat"

// The Android app and its native library need the Android SDK + NDK. They are only part of the build when
//   - -Ppico.android=true is passed (the Android workflow does), or
//   - local.properties has sdk.dir (a developer machine with Android Studio).
// Desktop / iOS / CI jobs without the SDK build fine without them.
val localProps = java.util.Properties().apply {
    val f = file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val androidEnabled = providers.gradleProperty("pico.android").map { it.toBoolean() }
    .getOrElse(localProps.getProperty("sdk.dir") != null)

include(":shared", ":desktopApp")
if (androidEnabled) include(":androidApp", ":llama")
