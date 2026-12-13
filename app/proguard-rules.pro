# DuoPlay — ProGuard / R8 rules (Phase 7 rewrite)
#
# Audited 2026-12-11 against the actual dependencies in
# app/build.gradle.kts. Rules for libraries the app does NOT use were
# removed (this file previously carried Firebase rules copied from
# another project — Firebase is not a dependency here — and blanket
# keeps for Ktor). Every rule left here names what it
# protects and why. Most libraries below ALSO ship their own consumer
# rules inside their AARs (Room, Hilt, WorkManager, Ktor);
# the rules here cover only what those consumer rules do not, plus
# the app's own reflection entry points.
#
# Release builds enable R8 + resource shrinking
# (app/build.gradle.kts: isMinifyEnabled / isShrinkResources).
# The minified release bundle MUST be tested on the PC
# (assembleRelease / bundleRelease) — Gradle cannot run on this VM.

# --- Room (androidx.room:room-runtime 2.8.5, KSP) ---
# Room generates its implementation at compile time, but R8 must not
# strip or rename the entities, DAOs and database class the generated
# code references by name.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao class *

# --- Hilt / Dagger (com.google.dagger:hilt-android 2.61, KSP) ---
# Hilt generates components and injects by generated class names.
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.internal.GeneratedComponent { *; }
-keep class **$$Hilt* { *; }
-keep class * extends javax.inject.Provider { *; }

# --- kotlinx.serialization (1.11.0) ---
# Serializers are looked up by reflection on the @Serializable class
# (Companion + generated $$serializer). Without these rules R8 strips
# the serializer of any DTO that is only ever reached through a
# generic decode call — which is every Supabase row and RPC param in
# this app (Profile, Pair, MatchRecord, Note, ChatMessage, LiveMove,
# the hearts RPC params). Applies to domain/model + data classes.
# Phase 4 audit addition: Signature — generic type signatures
# (e.g. List<Profile>) must survive for reflective serializer lookup
# through Supabase/Ktor generic decode paths; without it R8 may strip
# the type argument and decoding fails only in the release build.
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
}
-keepclassmembers class **$$serializer {
    static *** INSTANCE;
}
-keep class **$$serializer { *; }

# --- WorkManager (androidx.work:work-runtime-ktx 2.12.0) ---
# Workers are instantiated by reflection from their class names when
# the scheduled work runs. WorkManager ships consumer rules for its
# own classes, but the app's two workers are named here explicitly so
# a future R8/AGP change cannot silently drop them (a dropped worker
# fails silently: the reminder just never fires).
-keep class com.duoplay.app.notifications.NoteReminderWorker { *; }
-keep class com.duoplay.app.notifications.DailyReminderWorker { *; }

# --- Supabase / Ktor (supabase-kt 3.8.0, Ktor 3.5.1, OkHttp) ---
# No app rule needed: Ktor, OkHttp and supabase-kt ship consumer
# rules in their AARs, and every DTO they serialise is covered by the
# kotlinx.serialization rules above. (A previous blanket
# "-keep class io.ktor.**" was removed: it kept the whole HTTP client
# unshrunk for no reason.)
# --- Firebase: NOT a dependency. No rules. (Removed in Phase 7.)
# --- Gson: NOT used anywhere in the app. No rules.
# --- ZXing core (3.5.3): plain Java, no reflection. No rules.

# --- Crash reports ---
# Keep source file names + line numbers so Play Console crash reports
# stay readable after minification.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- Phase 4 audit notes (2026-12-13, no rules added beyond Signature) ---
# - Enum valueOf(name) is used for persisted/nav values (GameMode,
#   TreatStatus, DareStatus, PlayerId, ShipType, ReactionPhase,
#   BotDifficulty): R8 preserves enum constant names for
#   name()/valueOf(), so no keep is needed — but verify on the release
#   build (open a saved match / treat / dare after upgrade).
# - Navigation uses string routes (DuoPlayRoute.route), not
#   @Serializable type-safe routes: no keep needed.
# - Compose, DataStore, ZXing, OkHttp/Ktor, WorkManager, Hilt and Room
#   ship consumer rules in their AARs; the app-level keeps above cover
#   only app classes (entities/DAOs/database + generated _Impl via the
#   RoomDatabase-subclass rule, Hilt generated components, the two
#   workers whose class names are persisted in WorkManager's DB, and
#   every @Serializable DTO incl. Supabase-internal ones).
# - No Log/println calls exist in app code, so no
#   -assumenosideeffects log-stripping rule is needed.
