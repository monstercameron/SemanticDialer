# Native code finds these classes, methods and fields by name.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keep class dev.smartdialer.engine.summary.JevNative { *; }

# LiteRT's model download through Google Play refers to Google libraries that are left out on
# purpose. It must never be called.
-dontwarn com.google.android.play.**
-dontwarn com.google.android.gms.tasks.**
