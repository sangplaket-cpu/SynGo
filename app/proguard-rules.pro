# Keep SQLCipher native bindings
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**

# Keep Hilt / Room generated classes
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}

# R8 compatibility for Protobuf, Tink (security-crypto), and ZXing
-dontwarn sun.misc.Unsafe
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn com.google.crypto.tink.**
