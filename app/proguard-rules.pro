# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# net.pakutoma.jasmine.core.domain.extensions.hide the original source file name.
#-renamesourcefileattribute SourceFile

-keep class net.pakutoma.jasmine.user_dictionary.database.UserWord { *; }
-keep class net.pakutoma.jasmine.learning.database.LearnEntity { *; }
-keep class net.pakutoma.jasmine.custom_romaji.database.RomajiMapEntity { *; }
-keep class net.pakutoma.jasmine.ng_word.database.NgWord { *; }
-keep class net.pakutoma.jasmine.setting_activity.backup.PrefBackup { *; }
-keep class net.pakutoma.jasmine.setting_activity.backup.PrefEntry { *; }

# Keep Gson generic type metadata and annotations used by backup import/export parsing.
-keepattributes Signature
-keepattributes RuntimeVisibleAnnotations
-keepattributes RuntimeInvisibleAnnotations
-keepattributes *Annotation*
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Legacy data compatibility: Pair fields may still appear in old JSON payloads.
-keep class kotlin.Pair { *; }

# Keep JNI entry point for Pack v2 madvise wrapper (libkkc_madvise.so).
-keep class net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionNativeMadvise {
    private static native int nativeMadvise(java.nio.ByteBuffer, int);
}
