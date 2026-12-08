# Keep SQLCipher native bindings
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**

# Keep Hilt / Room generated classes
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
