// Top-level build file for DuoPlay.
// v1.4 toolchain (2026-12-10): BACK to AGP 8.5.2 / Gradle 8.12 / Kotlin 2.0.21 /
// compileSdk 37 -> 34, because Muhammad's Android Studio reports AGP 9.1.1 as
// incompatible ("Latest supported version is AGP 8.5.0"). The v1.2 upgrade to
// AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.4.21 / compileSdk 37 cannot be opened in
// his Studio, so the project is fitted to his Studio instead of asking him to
// update it. Supabase is downgraded with the toolchain (see app/build.gradle.kts):
// supabase-kt 3.9.0 pulls lifecycle 2.11 / kermit 2.2 / Ktor 3.6 (OkHttp 5.5),
// which need compileSdk 35-37, so it is replaced by supabase-kt 3.0.2 (v1.5:
// 3.1.4 was tried first, but its stdlib 2.1.20 / coroutines 1.10.1 are built
// with Kotlin 2.1.0, which Room 2.6.1's kapt processor cannot read — see
// README v1.5). 3.0.2 is the newest supabase-kt whose whole transitive tree
// is Kotlin 2.0 (3.0.3 adds Kotlin 2.1.0 support).
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("com.google.dagger.hilt.android") version "2.55" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21" apply false
}
