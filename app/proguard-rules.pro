# Watch Hub R8 rules (release builds shrink code and resources to keep the installed size small).
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,SourceFile,LineNumberTable

# Keep class/method names readable so a crash report from a release build names the real
# source location (R8 still shrinks unused code; only the renaming is turned off).
-dontobfuscate

# kotlinx.serialization: keep generated serializers of every @Serializable class
-keepclassmembers class **$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    static **$* Companion;
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.alyoushw.watchhub.**$$serializer { *; }
-dontwarn kotlinx.serialization.**

# Everything the app itself exposes by name (manifest, widgets, workers, JS bridges)
-keep class com.alyoushw.watchhub.player.casting.WatchHubCastOptions { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepclasseswithmembernames class * { native <methods>; }

# Media3 FFmpeg extension is loaded by reflection
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class androidx.media3.exoplayer.ffmpeg.** { *; }

# Torrent engine classes are referenced but its native library is not shipped
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
