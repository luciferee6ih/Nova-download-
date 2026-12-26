-keepattributes *Annotation*, InnerClasses, Signature, JavascriptInterface
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keep,includedescriptorclasses class app.nova.downloader.**$$serializer { *; }
-keepclassmembers class app.nova.downloader.** { *** Companion; }
-keepclasseswithmembers class app.nova.downloader.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# Room / WorkManager workers are created reflectively.
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
-keep class app.nova.downloader.NovaTileService { *; }
-dontwarn org.slf4j.**

# ------------------------------------------------------------------ 1.3 hardening
# Rename with a dictionary of confusing names (R8 still guarantees valid, unique identifiers).
-obfuscationdictionary obfuscation-dictionary.txt
-classobfuscationdictionary obfuscation-dictionary.txt
-packageobfuscationdictionary obfuscation-dictionary.txt
# The source is public (AGPL-3.0); this only makes the shipped binary awkward to repackage.
# Flatten the package tree: every class that can be renamed ends up in one unnamed package.
-repackageclasses ''
-allowaccessmodification
-overloadaggressively
# Keep line numbers (crash reports stay readable through the private mapping file) but hide the
# original file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# Strip developer logging from the release binary.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
# Kotlin reflection metadata is not needed at runtime and makes classes readable again.
-dontwarn kotlin.Metadata
# The integrity check must not be inlined away or stripped.
-keep class app.nova.downloader.security.Integrity { *; }
-keep class app.nova.downloader.security.Obf { *; }

# --- v1.3: Rhino (JS engine for extractors) references desktop-only classes absent on Android ---
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.engine.**
-dontwarn org.mozilla.javascript.tools.**
-keep class org.mozilla.javascript.** { *; }
# Rhino's optional invokedynamic linker (jdk.dynalink) and desktop JSR-223 bridge are JVM-only.
-dontwarn jdk.dynalink.**
-dontwarn org.mozilla.javascript.optimizer.**
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.classfile.**

# --- Beta 1: keep reflection-driven libraries intact under the aggressive rename/repackage above ---
# NewPipeExtractor (foss): services, time-ago pattern classes and localization are looked up reflectively.
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
-dontwarn edu.umd.cs.findbugs.annotations.**
# kotlinx.serialization: keep generated serializers for every @Serializable class in the app.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class app.nova.downloader.** { *; }
# Room: generated *_Impl classes are instantiated by name.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
# Manifest components (activities/services/receivers/providers) keep their names via AAPT rules;
# app-level classes constructed by WorkManager/reflection:
-keep class app.nova.downloader.** extends android.app.Service { *; }
-keep class app.nova.downloader.** extends android.content.BroadcastReceiver { *; }
# foss: YouTubeBridge loads the resolver by name (Class.forName) — keep its name and no-arg constructor.
-keep class app.nova.downloader.browser.NewPipeResolver { <init>(); *; }
-keep interface app.nova.downloader.browser.YouTubeResolver { *; }

# --- Beta 2 (foss): yt-dlp via youtubedl-android ---------------------------------------------
# The library maps yt-dlp's JSON with Jackson (reflection on its mapper classes and on Jackson's own
# deserializers) and loads its raw yt-dlp zipapp by resource id; keep it whole and unrenamed.
-keep class com.yausername.** { *; }
-keepclassmembers class com.yausername.** { *; }
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses
-keep class com.fasterxml.jackson.annotation.** { *; }
-keep class com.fasterxml.jackson.core.** { *; }
-keep class com.fasterxml.jackson.databind.** { *; }
-dontwarn com.fasterxml.jackson.databind.ext.**
-dontwarn com.fasterxml.jackson.databind.**
# commons-compress / commons-io optional codecs and desktop APIs
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-keep class org.apache.commons.compress.archivers.zip.** { *; }
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn java.nio.file.**
# Nova's own toolkit is referenced directly (Flavor.kt), but keep it readable in crash reports.
-keep class app.nova.downloader.browser.YtdlToolkit { *; }
