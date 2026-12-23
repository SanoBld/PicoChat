# JNI: classes that the native libraries name themselves
-keep class com.picochat.llama.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# The names stay readable: crash reports are useful without a mapping file, and the source is public anyway
-dontobfuscate

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontwarn kotlinx.serialization.**

# PDF text: fonts and filters are found by name, and so are the ciphers of protected files.
-keep class com.tom_roush.** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.** { *; }
-keep class org.bouncycastle.jcajce.provider.symmetric.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**

# Only used on a computer
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**

# Created by name: the database of WorkManager (background downloads) and its workers.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
