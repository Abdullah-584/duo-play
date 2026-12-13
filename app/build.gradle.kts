import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Phase 1 toolchain (2026-12-11): AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.4.21 /
// compileSdk 37, targetSdk 36, minSdk 26. AGP 9 has Kotlin built in, so there is
// no org.jetbrains.kotlin.android plugin and no kotlin-kapt — Room and Hilt
// use KSP (com.google.devtools.ksp 2.3.15). The v1.6 resolutionStrategy.force
// block is GONE: it existed only because Room 2.6.1's kapt processor could not
// read Kotlin 2.1 metadata; Room 2.8.5 + KSP handles current Kotlin metadata,
// so no Kotlin library needs pinning to a 2.0-era version any more.
// Supabase is 3.8.0 (not 3.9.0): 3.9.0 pulls Ktor 3.6.0 -> OkHttp 5.5.0, whose
// AAR declares minCompileSdk 37, which fails the AAR check at compileSdk 36.
// 3.8.0's whole tree fits SDK 36 (lifecycle-process 2.10.0, kermit 2.1.0,
// Ktor 3.5.1 -> OkHttp 5.3.2, browser 1.10.0). See README "Phase 1".
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) localProperties.load(localPropertiesFile.inputStream())

// Phase 7: release signing comes from untracked properties only.
// Muhammad creates his own keystore on his PC (see README "Phase 7" for
// the exact keytool command); no keystore is ever committed. When the
// properties are absent the release build still assembles, signed with
// the debug key, and prints a warning — it must NOT fail on a machine
// without a keystore, because Play's App Signing can sign the AAB
// server-side and because local debug builds must keep working.
val releaseStoreFilePath = localProperties.getProperty("release.storeFile", "")
val releaseStorePassword = localProperties.getProperty("release.storePassword", "")
val releaseKeyAlias = localProperties.getProperty("release.keyAlias", "")
val releaseKeyPassword = localProperties.getProperty("release.keyPassword", "")
val releaseStoreFile = when {
    releaseStoreFilePath.isBlank() -> null
    File(releaseStoreFilePath).isAbsolute -> File(releaseStoreFilePath)
    else -> rootProject.file(releaseStoreFilePath)
}
val hasReleaseSigning = releaseStoreFile != null && releaseStoreFile.exists() &&
    releaseStorePassword.isNotBlank() && releaseKeyAlias.isNotBlank() &&
    releaseKeyPassword.isNotBlank()
// ===== Worker C (Phase 4): opt-in release-signing guard =====
// Default OFF so CI / a machine without a keystore can still run
// assembleRelease (debug-signed, warning below). The Play upload build
// MUST turn it on so a debug-signed bundle can never be uploaded by
// mistake:  gradlew bundleRelease -Pduoplay.requireReleaseSigning=true
// (or set env DUOPLAY_REQUIRE_RELEASE_SIGNING=1).
val requireReleaseSigning =
    providers.gradleProperty("duoplay.requireReleaseSigning")
        .map { it.equals("true", ignoreCase = true) }.getOrElse(false) ||
        System.getenv("DUOPLAY_REQUIRE_RELEASE_SIGNING") == "1"
if (requireReleaseSigning && !hasReleaseSigning) {
    throw org.gradle.api.GradleException(
        "DuoPlay: duoplay.requireReleaseSigning is on but no release " +
            "keystore is configured. Set release.storeFile / " +
            "release.storePassword / release.keyAlias / " +
            "release.keyPassword in local.properties (see README " +
            "\"Release signing\" for the keytool command), or drop " +
            "-Pduoplay.requireReleaseSigning=true for a local-only build.",
    )
}
// ===== end Worker C release-signing guard =====
if (!hasReleaseSigning) {
    logger.warn(
        "DuoPlay: no release keystore configured (release.storeFile / " +
            "release.storePassword / release.keyAlias / release.keyPassword " +
            "in local.properties). Release builds will use the debug signing " +
            "config. Create a keystore with the keytool command in README " +
            "\"Phase 7\" before uploading to Play.",
    )
}

android {
    namespace = "com.duoplay.app"
    // +1 (2026-12-11): hilt-navigation-compose 1.4.0 and lifecycle 2.11.0
    // declare minCompileSdk 37, so compileSdk must be 37. targetSdk stays 36.
    compileSdk = 37

    defaultConfig {
        applicationId = "com.duoplay.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Supabase keys come from local.properties only. Never commit real keys.
        // Copy local.properties.example to local.properties and fill in your values.
        buildConfigField("String", "SUPABASE_URL", "\"${localProperties.getProperty("supabase.url", "")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${localProperties.getProperty("supabase.anonKey", "")}\"")
    }

    signingConfigs {
        // Phase 7: only created when a real keystore is configured (see
        // above). Without it the release build uses the debug signing
        // config and prints a warning instead of failing.
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // Phase 7: R8 + resource shrinking for the release build.
            // Rules are audited in proguard-rules.pro (only what the app
            // actually uses: Room, Hilt, kotlinx.serialization,
            // Supabase/Ktor, WorkManager). Test the release build
            // on the PC (assembleRelease) — Gradle cannot run on this VM.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // AGP 9: kotlinOptions is replaced by the kotlin compilerOptions block.
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    // Compose BOM 2026.06.00 -> compose 1.11.3, material3 1.4.0,
    // material-icons-extended 1.7.8. Do NOT take BOM 2026.09.00 (compose 1.12.1
    // declares minCompileSdk 37) or 2026.11.01/2026.12.00 (compose 1.13 needs
    // compileSdk 37.1) — both fail the AAR check at compileSdk 36. Versions
    // for the Compose artifacts below are managed by the BOM; do not pin them.
    val composeBom = platform("androidx.compose:compose-bom:2026.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    // core-ktx 1.18.0 declares minCompileSdk 36; 1.19.1 needs 37.
    implementation("androidx.core:core-ktx:1.18.0")
    // lifecycle 2.10.0 declares minCompileSdk 35; 2.11.0 needs 37.
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    // activity-compose 1.13.0 declares minCompileSdk 36.
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    // WorkManager 2.12.0 (latest stable, developer.android.com WorkManager
    // release notes, 23 Sep 2026): note reminders (one-time work) and the
    // daily 8pm reminder (periodic work). No AAR metadata constraint.
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Room 2.8.5 (latest 2.x stable). Since Room 2.7, room-ktx is merged into
    // room-runtime and ships as an empty artifact, so it is NOT declared here.
    // Room 2.7+ generates Kotlin sources under KSP.
    implementation("androidx.room:room-runtime:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("com.google.dagger:hilt-android:2.61")
    ksp("com.google.dagger:hilt-android-compiler:2.61")
    implementation("androidx.hilt:hilt-navigation-compose:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Supabase Kotlin SDK 3.8.0 (BOM aligns all module versions).
    // The pre-3.0.0 auth module name is NOT published from 3.0.0 — use auth-kt.
    // Ktor engine is required: supabase-kt 3.8.0 was released with Ktor 3.5.1.
    // v4 is still only 4.0.0-alpha-1 — do NOT migrate to it.
    implementation(platform("io.github.jan-tennert.supabase:bom:3.8.0"))
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:realtime-kt")
    implementation("io.github.jan-tennert.supabase:storage-kt")
    implementation("io.ktor:ktor-client-okhttp:3.5.1")
    // QR code for pairing (ZXing core only, drawn in Compose)
    implementation("com.google.zxing:core:3.5.3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}

// Phase 7: Room schema export (KSP argument). The JSON schema for the
// current database version is written to app/schemas/ on the first PC
// build; commit it — it is the record the next migration is written
// against. See data/local/AppDatabase.kt (MIGRATION_2_3).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Phase 4 (Play release): placeholder-URL guard. The privacy-policy and
// account-deletion URLs in AppLinks.kt must be the real hosted GitHub
// Pages URLs before anything is uploaded to Play, so a release build
// FAILS if a placeholder URL pattern is still present anywhere in the
// shipped sources (Kotlin under src/main, XML under src/main/res).
// The patterns are URL-shaped on purpose: the email hint
// "you@example.com" in strings.xml must NOT trip this guard, and it
// does not — it contains none of the three patterns below.
// Wired into assembleRelease and bundleRelease only, so debug builds
// and CI's debug/unit-test jobs are unaffected. No inputs/outputs are
// declared, so the check always runs when a release task depends on it.
val placeholderUrlPatterns = listOf(
    "https://example.com",
    "duoplay.example.com",
    "example.com/duoplay",
)
val mainSourceDir = file("src/main")

val verifyNoPlaceholderUrls by tasks.registering {
    group = "verification"
    description = "Fails if placeholder URLs remain in src/main (Kotlin or res XML)."
    doLast {
        val offenders = mutableListOf<String>()
        if (mainSourceDir.exists()) {
            mainSourceDir.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
                .forEach { sourceFile ->
                    val text = sourceFile.readText()
                    placeholderUrlPatterns.forEach { pattern ->
                        if (text.contains(pattern)) {
                            offenders += "${sourceFile.relativeTo(projectDir)} contains '$pattern'"
                        }
                    }
                }
        }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "Placeholder URLs must be replaced with the real hosted URLs " +
                    "(see AppLinks.kt and docs/account-deletion-page.md) before " +
                    "a release build:\n" + offenders.joinToString("\n") { "  - $it" },
            )
        }
    }
}

// AGP creates assembleRelease / bundleRelease; matching + configureEach
// also covers them if they are registered after this block runs.
tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }
    .configureEach { dependsOn(verifyNoPlaceholderUrls) }
