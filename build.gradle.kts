// Top-level build file for DuoPlay.
// Phase 1 toolchain (2026-12-11): AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.4.21 /
// compileSdk 37, targetSdk 36, minSdk 26. AGP 9 has Kotlin built in, so there is
// no org.jetbrains.kotlin.android plugin and no kotlin-kapt — Room and Hilt
// use KSP 2.3.15. Requires Android Studio Panda 3 | 2025.3.3 (Patch 1
// recommended): the official AGP/Studio table lists Panda 3 as supporting
// AGP 7.0-9.1. See README "Phase 1" for the full version table and sources.
plugins {
    id("com.android.application") version "9.1.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.15" apply false
    id("com.google.dagger.hilt.android") version "2.61" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
}
