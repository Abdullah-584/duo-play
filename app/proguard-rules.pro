# Word Search Adventure — ProGuard / R8 rules

# --- Room ---
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao class *
-dontwarn androidx.room.paging.**

# --- Hilt / Dagger ---
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.internal.GeneratedComponent { *; }
-keep class **$$Hilt* { *; }
-keep class * extends javax.inject.Provider { *; }

# --- kotlinx.serialization ---
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
}
-keepclassmembers class **$$serializer {
    static *** INSTANCE;
}
# Keep generated serializers for Room entities / DTOs
-keep class **$$serializer { *; }

# --- Supabase / Ktor ---
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**

# --- Firebase ---
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# --- AdMob ---
-keep class com.google.android.gms.ads.** { *; }

# --- General ---
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
