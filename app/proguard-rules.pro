# kotlinx.serialization: keep generated serializers for navigation routes and backup payloads.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class com.buildledger.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.buildledger.**$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class com.buildledger.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# SQLCipher JNI
-keep class net.zetetic.database.** { *; }
-keep class net.sqlcipher.** { *; }
# ML Kit bundled text recognition
-keep class com.google.mlkit.vision.text.** { *; }

# ML Kit creates these by name at app start (manifest meta-data). R8 keeps the classes but strips their constructors, and the
# release app then crashes before its first screen. Checked by scripts/release_smoke.sh.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
