// SPDX-License-Identifier: GPL-3.0-or-later

// The Android Gradle plugin brings Kotlin with it (2.2.10); the two Kotlin
// compiler plugins below must be that same version.
plugins {
    id("com.android.application") version "9.2.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10" apply false
}
