# R8 for encore (make R8=1). Shrinking and optimising only: names are kept (-dontobfuscate), so the JNI functions in
# libencore.so (Java_com_megarohas_amtv_Core_*), the page's JavaScript interfaces and stack traces stay as written.
# The manifest's classes come from aapt2 (--proguard); the media3 libraries bring their own rules (from their AARs).

-dontobfuscate
-allowaccessmodification
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Native methods, and the classes that declare them (Rust's JNI functions are found by these names).
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.megarohas.amtv.Core { *; }

# What the WebView pages call (AmtvNative.*).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# The FFmpeg audio extension: its native code reaches into these classes, and the player loads it by reflection.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class androidx.media3.decoder.DecoderInputBuffer { *; }
-keep class androidx.media3.decoder.SimpleDecoderOutputBuffer { *; }
-keep class androidx.media3.exoplayer.DefaultRenderersFactory { *; }

# Libraries referring to annotation and platform classes that are not in the APK.
-dontwarn com.google.errorprone.**
-dontwarn com.google.j2objc.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlin.**
-dontwarn sun.misc.**
-dontwarn java.lang.invoke.**
-dontwarn com.google.common.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn androidx.annotation.**
-ignorewarnings

# Interfaces whose methods only native code calls (libairplay.so calls onEvent/onArt): without this R8 sees no
# caller, drops the methods and merges the listener away, and every event from the receiver is lost silently.
-keep interface com.megarohas.amtv.airplay.AirPlayNative$Listener { *; }
-keep class * implements com.megarohas.amtv.airplay.AirPlayNative$Listener { *; }
