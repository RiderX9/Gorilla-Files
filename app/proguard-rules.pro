# Kotlin & Serialization
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep @kotlinx.serialization.Serializable class com.example.files.** { *; }
-keepclassmembers class com.example.files.**$$serializer { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Google Tink Crypto
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.subtle.EngineFactory
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Apache POI / XMLBeans / StAX (Android headless)
-keep class org.apache.poi.** { *; }
-keep class org.apache.xmlbeans.** { *; }
-keep class org.openxmlformats.schemas.** { *; }
-keep class com.microsoft.schemas.** { *; }
-keep class com.fasterxml.aalto.** { *; }
-keep class org.codehaus.stax2.** { *; }
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn javax.imageio.**
-dontwarn java.beans.**
-dontwarn org.apache.poi.**
-dontwarn org.apache.xmlbeans.**
-dontwarn org.apache.logging.log4j.**
-dontwarn sun.misc.Unsafe
-dontwarn java.lang.management.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.collections4.**
-dontwarn org.openxmlformats.schemas.**
-dontwarn com.microsoft.schemas.**
-dontwarn javax.xml.stream.**

# Archives (Zip4j, Commons Compress, XZ, Junrar)
-keep class net.lingala.zip4j.** { *; }
-keep class com.github.junrar.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn com.github.junrar.**
-dontwarn org.slf4j.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.**

# libsu
-keep class com.topjohnwu.superuser.** { *; }

# Coil 3
-dontwarn coil3.**

# AboutLibraries
-keep class com.mikepenz.aboutlibraries.** { *; }
