// SPDX-License-Identifier: GPL-3.0-or-later

import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Where this app's source is published, for About's Source row and for
// whoever is handed a copy. Empty leaves the row out.
val sourceUrl = "https://github.com/sitrelltech/tablet-timegrapher"

// Who holds the copyright in the app's own code, as About and NOTICE.md
// say it. Empty leaves the row out.
val copyright = "Copyright (C) 2026 Sitrell Tech LLC"

// The commit this copy is built from, and whether the tree held changes
// not committed: with the source's address, how a copy's exact source is
// found (GPL-3.0, section 6). Empty where there is no git to ask.
fun git(vararg args: String): String? = runCatching {
    providers.exec {
        commandLine("git", *args)
        workingDir = rootDir
        isIgnoreExitValue = true
    }.let { run -> run.standardOutput.asText.get().takeIf { run.result.get().exitValue == 0 } }
}.getOrNull()

val gitCommit = git("rev-parse", "--short=12", "HEAD")?.trim().orEmpty()
val gitDirty = git("status", "--porcelain")?.isNotBlank() ?: false

// The ID a copy is installed under. -PapplicationId=... builds one that
// updates a copy installed under another ID where it is, with its takes
// (README, Putting it on a tablet). The code's own package does not change.
val appId = providers.gradleProperty("applicationId").getOrElse("com.sitrelltech.tablettimegrapher")

// The owner's release key, where this computer has one: keystore.properties beside settings.gradle.kts
// names the keystore (storeFile, kept outside the repository), its alias (keyAlias) and their passwords
// (storePassword, keyPassword). The file and every keystore are kept out of git by .gitignore. Without
// it the release build is left unsigned, as before (README, Releases; DECISIONS 121).
val releaseKey: Properties? = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    // The owner's choice (DECISIONS.md, 32). It is the app's identity on a
    // tablet: a copy under another ID is a separate app with its own takes.
    namespace = "com.sitrelltech.tablettimegrapher"
    compileSdk = 36
    ndkVersion = "27.1.12297006"

    defaultConfig {
        applicationId = appId
        minSdk = 26
        targetSdk = 36
        // 1.0.1, the second release (DECISIONS 124): each release a higher versionCode than the one before (121).
        versionCode = 2
        versionName = "1.0.1"
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("boolean", "GIT_DIRTY", "$gitDirty")
        buildConfigField("String", "SOURCE_URL", "\"$sourceUrl\"")
        buildConfigField("String", "COPYRIGHT", "\"$copyright\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // A tablet, and the emulator.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        releaseKey?.let { key ->
            create("release") {
                storeFile = file(key.getProperty("storeFile"))
                storePassword = key.getProperty("storePassword")
                keyAlias = key.getProperty("keyAlias")
                keyPassword = key.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // The copy to hand on: shrunk by R8 as the bench copy is, and signed with the owner's own key
        // where this computer has it, so each release installs over the one before (DECISIONS 121).
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // The copy for the tablet on the bench: not debuggable and shrunk by R8, as a Compose app's
        // speed is only judged on such a build, and signed with this computer's debug key, so it
        // installs over a debug copy there and keeps its takes (DECISIONS 47). Not one to hand on.
        create("bench") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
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

    // Lint's check before a build that is not debuggable fails inside lint itself on this project's
    // Gradle scripts ("findFirCompiledSymbol only works on compiled declarations", lint 9.2.1), so
    // the bench copy is built without it.
    lint {
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// cargo from where rustup puts it (CARGO_HOME, or .cargo in the home
// folder) when it is there, and by name otherwise. A terminal opened before
// Rust was installed doesn't have it on its PATH yet; this builds there too.
val cargo: String = run {
    val exe = if (System.getProperty("os.name").startsWith("Windows")) "cargo.exe" else "cargo"
    val home = System.getenv("CARGO_HOME")?.let { File(it) }
        ?: File(System.getProperty("user.home"), ".cargo")
    File(home, "bin/$exe").takeIf { it.isFile }?.absolutePath ?: "cargo"
}

// The native library: Peter Hudson's timegrapher-core behind the bridge,
// built for each ABI by cargo-ndk into src/main/jniLibs. Skip it with
// -PskipCargo when the libraries are already there.
val cargoNdk by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds the Rust bridge (timegrapher-core) for Android with cargo-ndk."
    val bridge = rootProject.layout.projectDirectory.dir("bridge")
    val out = layout.projectDirectory.dir("src/main/jniLibs")
    workingDir = bridge.asFile
    // The shared library alone (`rustc --crate-type cdylib`): built with the tests' library
    // beside it, as `build` does, link-time optimisation never reached it (DECISIONS 56).
    // `--locked`: built from Cargo.lock as it is, which the third-party notices are checked
    // against, or not at all; cargo would otherwise rewrite it quietly (DECISIONS 72).
    commandLine(
        cargo, "ndk", "-P", "26",
        "-t", "arm64-v8a", "-t", "x86_64",
        "-o", out.asFile.absolutePath,
        "rustc", "--release", "--locked", "--lib", "--crate-type", "cdylib",
    )
    // Linked with the NDK pinned above (ndkVersion), where the Android plugin finds it: cargo-ndk
    // takes ANDROID_NDK_HOME before all else and, with none set, the newest NDK under the SDK,
    // which need not be the one pinned. Asked for only as the task runs, so a build with
    // -PskipCargo needs no NDK (DECISIONS 136).
    val ndk = androidComponents.sdkComponents.ndkDirectory
    doFirst { (this as Exec).environment("ANDROID_NDK_HOME", ndk.get().asFile.absolutePath) }
    inputs.dir(bridge.dir("src"))
    inputs.files(bridge.file("Cargo.toml"), bridge.file("Cargo.lock"), bridge.file("build.rs"))
    outputs.dir(out)
    onlyIf { !providers.gradleProperty("skipCargo").isPresent }
}

tasks.named("preBuild") {
    dependsOn(cargoNdk)
}

// The third-party notices in the APK, and the check that they are not
// behind the libraries the app is built with.
extra["cargo"] = cargo
apply(from = "third-party.gradle.kts")

dependencies {
    val compose = "1.9.3"
    implementation("androidx.compose.runtime:runtime:$compose")
    implementation("androidx.compose.ui:ui:$compose")
    implementation("androidx.compose.ui:ui-graphics:$compose")
    implementation("androidx.compose.ui:ui-text:$compose")
    implementation("androidx.compose.foundation:foundation:$compose")
    implementation("androidx.compose.animation:animation:$compose")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:$compose")
    debugImplementation("androidx.compose.ui:ui-test-manifest:$compose")
}
