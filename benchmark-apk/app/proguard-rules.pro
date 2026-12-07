# ProGuard rules for ASR Benchmark
# Keep JNI native method names
-keepclassmembers class com.example.asrbenchmark.WhisperCppEngine {
    native <methods>;
}
-keepclassmembers class com.example.asrbenchmark.SherpaOnnxEngine {
    native <methods>;
}

# Keep serialization classes
-keep class kotlinx.serialization.** { *; }
-keep @kotlinx.serialization.Serializable class * {
    <fields>;
}

# Keep benchmark data classes
-keep class com.example.asrbenchmark.model.** { *; }

# Keep ExoPlayer classes
-keep class com.google.android.exoplayer2.** { *; }

# Keep sherpa-onnx classes
-keep class com.k2fsa.sherpa.onnx.** { *; }