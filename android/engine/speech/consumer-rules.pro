# Native code finds these classes, methods and fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class ai.moonshine.voice.** { *; }
-keep class com.google.mediapipe.** { *; }

# Moonshine's model downloader and MediaPipe's telemetry transport are left out on purpose.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn androidx.work.**
-dontwarn com.google.android.datatransport.**
-dontwarn com.google.auto.value.**
-dontwarn com.google.mediapipe.proto.**
-dontwarn javax.annotation.**
