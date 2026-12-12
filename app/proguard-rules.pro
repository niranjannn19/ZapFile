# Rules for shrinking the release build (R8).
# Most libraries bring their own rules. These cover the ones that load classes by name,
# use native code, or mention optional parts we don't include.

# Our own job data is saved as JSON (kotlinx.serialization brings its rules; this keeps names readable in crash reports).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---- PdfBox-Android: fonts, filters and resources are looked up by name ----
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.xml.**

# ---- LiteRT (AI Enlarge): called from native code ----
-keep class com.google.ai.edge.litert.** { *; }
-keep class org.tensorflow.lite.** { *; }
-dontwarn com.google.ai.edge.litert.**
-dontwarn org.tensorflow.lite.**

# ---- AndroidSVG ----
-keep class com.caverock.androidsvg.** { *; }

# ---- jump3r (MP3): plain Java, kept whole to be safe ----
-keep class de.sciss.jump3r.** { *; }
-keep class mp3.** { *; }
# Desktop Java sound classes, only used by a part of jump3r the app never calls.
-dontwarn javax.sound.sampled.**

# ---- Apache Commons Compress: optional formats we don't ship ----
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn org.apache.commons.compress.harmony.**
-dontwarn org.apache.commons.lang3.**
-dontwarn org.apache.commons.codec.**

# ---- Printing web pages to PDF uses Android's print callbacks from inside android.print ----
-keep class android.print.PdfPrint { *; }
