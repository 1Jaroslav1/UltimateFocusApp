# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Kotlin Serialization (type-safe navigation)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.ultimatefocus.app.ui.navigation.**$$serializer { *; }
-keepclassmembers class com.ultimatefocus.app.ui.navigation.** { *** Companion; }
-keepclasseswithmembers class com.ultimatefocus.app.ui.navigation.** { kotlinx.serialization.KSerializer serializer(...); }
