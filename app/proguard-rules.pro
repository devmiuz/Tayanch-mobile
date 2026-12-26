# Pillar 7 (AppSec): R8 hardening. Keep kotlinx.serialization metadata so the
# obfuscated release build can still (de)serialize our DTOs.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class uz.tayanch.app.data.dto.** {
    *** Companion;
}
-keepclasseswithmembers class uz.tayanch.app.data.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Ktor pulls in optional engines via reflection; silence the warnings.
-dontwarn io.ktor.**
-dontwarn org.slf4j.**

# Agora calls back into these classes from native code.
-keep class io.agora.** { *; }
-dontwarn io.agora.**

# WorkManager creates these by reflection. Its own rules keep the classes but not the
# constructors, and since AGP 9 those are removed: the release app crashed at start.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class * extends androidx.work.InputMerger { <init>(); }
