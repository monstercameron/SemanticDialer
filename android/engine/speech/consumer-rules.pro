# Native code finds these classes, methods and fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class ai.moonshine.voice.** { *; }

# Moonshine's model downloader refers to libraries that are left out on purpose. It is never called.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn androidx.work.**
