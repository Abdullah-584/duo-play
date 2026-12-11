import java.util.Properties

// v1.5 kapt fix (2026-12-10): Supabase 3.1.4 -> 3.0.2 with Ktor 3.0.1.
// 3.1.4's transitive tree (stdlib 2.1.20, coroutines 1.10.1) is built with
// Kotlin 2.1.0, and Room 2.6.1's kapt processor cannot read Kotlin 2.1
// metadata (max 2.0.0) — see README "v1.5 kapt fix". 3.0.2 is the newest
// supabase-kt whose whole transitive tree is Kotlin 2.0 (3.0.3 adds Kotlin
// 2.1.0 support). AGP 8.5.2 / Kotlin 2.0.21 / compileSdk 34 unchanged.
// AGP 8.5.2 needs the kotlin-android plugin and kapt (no KSP, no built-in Kotlin).
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("kotlin-kapt")
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) localProperties.load(localPropertiesFile.inputStream())

android {
    namespace = "com.duoplay.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.duoplay.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Supabase keys come from local.properties only. Never commit real keys.
        // Copy local.properties.example to local.properties and fill in your values.
        buildConfigField("String", "SUPABASE_URL", "\"${localProperties.getProperty("supabase.url", "")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${localProperties.getProperty("supabase.anonKey", "")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.3.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.0")
    implementation("androidx.navigation:navigation-compose:2.7.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    // Hilt 2.55 is the newest Hilt on kotlin-stdlib 2.0.21. Hilt 2.56.1+ pulls
    // stdlib 2.1.x (metadata 2.1.0), which Room 2.6.1's kapt processor cannot read.
    implementation("com.google.dagger:hilt-android:2.55")
    kapt("com.google.dagger:hilt-android-compiler:2.55")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Supabase Kotlin SDK 3.0.2 (BOM aligns all module versions).
    // The pre-3.0.0 auth module name is NOT published from 3.0.0 — use auth-kt.
    // Ktor engine is required: supabase-kt 3.0.2 was released with Ktor 3.0.1.
    implementation(platform("io.github.jan-tennert.supabase:bom:3.0.2"))
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:realtime-kt")
    implementation("io.github.jan-tennert.supabase:storage-kt")
    implementation("io.ktor:ktor-client-okhttp:3.0.1")
    // QR code for pairing (ZXing core only, drawn in Compose)
    implementation("com.google.zxing:core:3.5.3")
    // AdMob — TEST IDs only in code; swap for real IDs before release.
    implementation("com.google.android.gms:play-services-ads:23.4.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
