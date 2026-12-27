import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

val localProperties = Properties().apply {
    val localPropsFile = rootProject.file("local.properties")
    if (localPropsFile.exists()) load(localPropsFile.inputStream())
}

fun localOrEnv(property: String, environment: String): String =
    localProperties.getProperty(property) ?: System.getenv(environment) ?: ""

fun buildConfigString(value: String): String =
    "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\r", "\\r")
        .replace("\n", "\\n") + "\""

// Crash/ANR reports go to the HereLiesAz/workflows gateway, which files them as issues
// on this repo. The token ships in a public APK; it only filters stray traffic.
val acraUrl = localOrEnv("acra.url", "ACRA_URL")
    .ifBlank { "https://workflows.hereliesaz.workers.dev/crash-report/illumera" }
val acraToken = localOrEnv("acra.token", "ACRA_TOKEN").ifBlank { "illumera-crash-reports-v1" }
val tmdbApiKey = localOrEnv("tmdb.api_key", "TMDB_API_KEY")
val traktClientId = localOrEnv("TRAKT_CLIENT_ID", "TRAKT_CLIENT_ID")
val traktClientSecret = localOrEnv("TRAKT_CLIENT_SECRET", "TRAKT_CLIENT_SECRET")

fun releaseSigningProp(propKey: String, envKey: String): String = localOrEnv(propKey, envKey)

// Signing arrives from HereLiesAz/workflows android-play-release / android-github-release as the
// four standard variables. KEY_PASSWORD falls back to the store password when it is not set.
val releaseStoreFile = releaseSigningProp("release.storeFile", "KEYSTORE_FILE")
val releaseStorePassword = releaseSigningProp("release.storePassword", "KEYSTORE_PASSWORD")
val releaseKeyAlias = releaseSigningProp("release.keyAlias", "KEY_ALIAS")
val releaseKeyPassword = releaseSigningProp("release.keyPassword", "KEY_PASSWORD")
    .ifBlank { releaseStorePassword }
// Release versions come from HereLiesAz/workflows as -PversionCode/-PversionName (Play: its
// highest code + 1; GitHub: the version contract's encoded code). Local builds fall back to the
// last published pair in version.properties.
val versionProperties = Properties().apply {
    val file = rootProject.file("version.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val appVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull()
    ?: versionProperties.getProperty("versionCode")?.trim()?.toIntOrNull() ?: 1
val appVersionName = (project.findProperty("versionName") as String?)
    ?: versionProperties.getProperty("versionName")?.trim() ?: "0.0.0.0"

val hasReleaseKeystore = releaseStoreFile.isNotBlank() &&
    releaseStorePassword.isNotBlank() &&
    releaseKeyAlias.isNotBlank() &&
    releaseKeyPassword.isNotBlank() &&
    rootProject.file(releaseStoreFile).isFile

// Export Room schemas so each version is reviewable in git and migrations can be
// verified against the exact previous schema. The Room Gradle plugin writes per-variant
// and copies into this directory, avoiding the concurrent-write race a plain
// ksp room.schemaLocation arg caused across debug/release/play.
room {
    schemaDirectory("$projectDir/schemas")
}

// About screen content comes straight from the repo documents, so the app never carries a
// second copy: README.md (intro), docs/USER_GUIDE.md and automatic Git release notes.
// The store what's-new file is a fallback for source archives without usable Git history. They are
// registered as a generated assets directory per variant (see androidComponents below), which
// is what makes merge, lint and bundle tasks depend on this task.
abstract class SyncAboutAssets : DefaultTask() {
    @get:InputFile abstract val readme: RegularFileProperty
    @get:InputFile abstract val guide: RegularFileProperty
    @get:InputFile abstract val whatsNew: RegularFileProperty
    @get:Input abstract val generatedChanges: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun sync() {
        val about = outputDir.get().asFile.resolve("about").apply { deleteRecursively(); mkdirs() }
        readme.get().asFile.copyTo(about.resolve("README.md"))
        guide.get().asFile.copyTo(about.resolve("USER_GUIDE.md"))
        about.resolve("WHATS_NEW.txt").writeText(
            generatedChanges.get().ifBlank { whatsNew.get().asFile.readText() }
        )
    }
}

// GitHub and Play release jobs check out full history. Exclude the current release's
// grouped tag so concurrent publication cannot change the range for the same version.
// Gradle tracks the computed text as an input; source archives use the curated fallback.
val bundledChanges = providers.provider {
    fun gitOutput(vararg args: String): String = runCatching {
        val command = providers.exec {
            workingDir(rootProject.projectDir)
            commandLine(listOf("git") + args)
            isIgnoreExitValue = true
        }
        if (command.result.get().exitValue == 0) command.standardOutput.asText.get().trim() else ""
    }.getOrDefault("")
    val group = appVersionName.substringBeforeLast('.')
    val previous = gitOutput("describe", "--tags", "--abbrev=0", "--match", "[0-9]*",
        "--exclude", group, "HEAD")
    if (previous.isBlank()) "" else gitOutput("log", "--no-merges", "--format=%s",
        "--max-count=100", "$previous..HEAD").lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.contains("[skip ci]", ignoreCase = true) &&
            !it.startsWith("chore(version)") && !it.startsWith("Merge ") }
        .distinct().take(40).joinToString("\n") { "• $it" }
}

val syncAboutAssets by tasks.registering(SyncAboutAssets::class) {
    readme.set(rootProject.layout.projectDirectory.file("README.md"))
    guide.set(rootProject.layout.projectDirectory.file("docs/USER_GUIDE.md"))
    whatsNew.set(rootProject.layout.projectDirectory.file("distribution/whatsnew/whatsnew-en-US"))
    generatedChanges.set(bundledChanges)
    outputDir.set(layout.buildDirectory.dir("generated/aboutAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(syncAboutAssets, SyncAboutAssets::outputDir)
    }
}

// Robolectric's Android jars, resolved by Gradle (cached, retried) instead of downloaded from
// Maven Central while the tests run, where a 429 fails the release. One configuration per SDK:
// a shared one would keep only the newest version. Add a line here for any new @Config(sdk).
val robolectricJars = mapOf(
    34 to "14-robolectric-10818077-i7",
    36 to "16-robolectric-13921718-i7"
).map { (sdk, version) ->
    configurations.create("robolectricSdk$sdk") { isTransitive = false }.also {
        dependencies.add(it.name, "org.robolectric:android-all-instrumented:$version")
    }
}
val syncRobolectricJars = tasks.register<Sync>("syncRobolectricJars") {
    from(robolectricJars)
    into(layout.buildDirectory.dir("robolectric-jars"))
}

android {
    namespace = "com.hereliesaz.illumera"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.hereliesaz.illumera"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "GITHUB_OWNER", buildConfigString("HereLiesAz"))
        buildConfigField("String", "GITHUB_REPO", buildConfigString("illumera"))
        buildConfigField("boolean", "ENABLE_SELF_UPDATE", "true")
        buildConfigField("boolean", "USE_PLAY_UPDATES", "false")
        // Automatic crash/ANR reporting availability. Off by default (debug builds);
        // the GitHub release build turns it on until illumera reaches stable production
        // (the user can opt out in Settings), and the Play build keeps it off.
        buildConfigField("boolean", "CRASH_REPORTING_AVAILABLE", "false")

        buildConfigField("String", "ACRA_URL", buildConfigString(acraUrl))
        buildConfigField("String", "ACRA_TOKEN", buildConfigString(acraToken))
        buildConfigField("String", "TMDB_API_KEY", buildConfigString(tmdbApiKey))
        buildConfigField("String", "TRAKT_CLIENT_ID", buildConfigString(traktClientId))
        buildConfigField("String", "TRAKT_CLIENT_SECRET", buildConfigString(traktClientSecret))
        // Soundtrack addon (HereLiesAz/stremio-soundtrack) serving per-title song lists.
        buildConfigField("String", "SOUNDTRACK_ADDON_URL", buildConfigString("https://stremio-soundtrack.hereliesaz.workers.dev"))

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test"
            resValue("string", "app_name", "illumera Test")
        }
        release {
            buildConfigField("boolean", "CRASH_REPORTING_AVAILABLE", "true")
            // Bundles native debug symbols into the AAB so Play symbolicates native crashes/ANRs.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "ENABLE_SELF_UPDATE", "false")
            buildConfigField("boolean", "USE_PLAY_UPDATES", "true")
            buildConfigField("boolean", "CRASH_REPORTING_AVAILABLE", "false")
        }
    }

    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.dependsOn(syncRobolectricJars)
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty(
                "robolectric.dependency.dir",
                layout.buildDirectory.dir("robolectric-jars").get().asFile.absolutePath
            )
            // Full traces in the CI log: an UncaughtExceptionsBeforeTest names the test that
            // received a leaked exception; only its suppressed cause names the leak.
            it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            it.jvmArgs(
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED",
                "--add-opens=java.base/java.text=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED"
            )
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// Release/Play artifacts must be installable. Debug builds remain credential-free, but
// assembling or bundling a distributable artifact without the release keystore is an error,
// not a silently-successful unsigned APK/AAB.
val signingRequiredTasks = setOf("assembleRelease", "bundleRelease", "assemblePlay", "bundlePlay")
gradle.taskGraph.whenReady(Action<org.gradle.api.execution.TaskExecutionGraph> {
    val requiresSigning = allTasks.any { task ->
        task.project.path == project.path && task.name in signingRequiredTasks
    }
    if (requiresSigning && !hasReleaseKeystore) {
        throw GradleException(
            "Release signing credentials are required. Configure release.storeFile, " +
                "release.storePassword, release.keyAlias, and release.keyPassword " +
                "(or KEYSTORE_FILE, KEYSTORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD)."
        )
    }
})

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget("21")
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(project.layout.projectDirectory.file("compose_stability_config.conf"))
}

dependencies {
    implementation("com.github.HereLiesAz.AzNavRail:aznavrail-updates-compat:e7f970f591f14ec9fa332da2ee2408a1d2fbcaa4")
    implementation(project(":assrender"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)
    implementation(libs.okhttp.logging.interceptor)

    implementation(libs.coil.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.androidx.compose.animation.core)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)

    implementation(project(":playbackcore"))
    implementation(files("../playbackcore/libs/lib-exoplayer-release.aar"))
    implementation(files("../playbackcore/libs/lib-decoder-av1-release.aar"))
    implementation(files("../playbackcore/libs/lib-decoder-ffmpeg-release.aar"))
    implementation(files("../playbackcore/libs/lib-decoder-iamf-release.aar"))
    implementation(files("../playbackcore/libs/lib-decoder-mpegh-release.aar"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    // Robolectric 4.16.1 requests bcprov 1.81. Pin to latest patched release.
    testImplementation("org.bouncycastle:bcprov-jdk18on:1.86")
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.86")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("io.mockk:mockk:1.14.11")
    testImplementation("androidx.room:room-testing:2.8.4")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.0")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.okhttp)
    implementation(libs.nanohttpd)
    implementation(libs.zxing.core)
    // Google Play-distributed builds use Play's native in-app update UI.
    // Kept in the shared artifact so the common update coordinator compiles;
    // BuildConfig.USE_PLAY_UPDATES ensures GitHub builds never invoke it.
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    implementation(libs.androidx.security.crypto)
    implementation(libs.acra.http)
    implementation(libs.acra.toast)
}
