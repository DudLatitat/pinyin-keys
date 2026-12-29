# Strip verbose/debug logging from release builds (see CLAUDE.md).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# kotlinx.serialization: keep generated serializers for our data classes.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class com.pinyinkeys.ime.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.pinyinkeys.ime.translate.** { *; }

# Tink (used by EncryptedSharedPreferences) references compile-time-only annotations.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# OkHttp optional non-Android TLS providers + houbb/pinyin reflection-safe rules.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-keep class com.github.houbb.pinyin.** { *; }
-dontwarn com.github.houbb.**

# Keep class names readable (the code is open source anyway), so error messages
# and logs name the real error type. Shrinking still removes unused code.
-dontobfuscate
