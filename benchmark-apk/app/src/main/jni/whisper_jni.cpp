#include <jni.h>
#include <string>
#include <vector>
#include <whisper.h>

// Helper to convert Java string to std::string
static std::string jstringToString(JNIEnv* env, jstring jstr) {
    if (!jstr) return "";
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return result;
}

// Helper to convert std::string to Java string
static jstring stringToJstring(JNIEnv* env, const std::string& str) {
    return env->NewStringUTF(str.c_str());
}

// Helper to convert jfloatArray to std::vector<float>
static std::vector<float> jfloatArrayToVector(JNIEnv* env, jfloatArray jarr) {
    if (!jarr) return {};
    jsize len = env->GetArrayLength(jarr);
    std::vector<float> result(len);
    env->GetFloatArrayRegion(jarr, 0, len, result.data());
    return result;
}

// ============================================================================
// WhisperContext - manages whisper.cpp context lifecycle
// ============================================================================

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_asrbenchmark_WhisperCppEngine_nativeInit(JNIEnv* env, jclass clazz, jstring modelPath) {
    std::string path = jstringToString(env, modelPath);
    
    struct whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;  // CPU only for benchmark
    params.flash_attn = false;
    
    struct whisper_context* ctx = whisper_init_from_file_with_params(path.c_str(), params);
    
    if (!ctx) {
        return 0;
    }
    
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_asrbenchmark_WhisperCppEngine_nativeFree(JNIEnv* env, jclass clazz, jlong ctxPtr) {
    struct whisper_context* ctx = reinterpret_cast<struct whisper_context*>(ctxPtr);
    if (ctx) {
        whisper_free(ctx);
    }
}

// ============================================================================
// Transcription - offline batch mode
// ============================================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_asrbenchmark_WhisperCppEngine_nativeTranscribe(JNIEnv* env, jclass clazz, 
                                                                 jlong ctxPtr, 
                                                                 jfloatArray audioData, 
                                                                 jint sampleRate,
                                                                 jboolean enableTimestamps) {
    struct whisper_context* ctx = reinterpret_cast<struct whisper_context*>(ctxPtr);
    if (!ctx) {
        return stringToJstring(env, "");
    }
    
    std::vector<float> samples = jfloatArrayToVector(env, audioData);
    if (samples.empty()) {
        return stringToJstring(env, "");
    }
    
    // Resample to 16kHz if needed (whisper.cpp expects 16kHz)
    // For benchmark, we assume input is already 16kHz
    
    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "es";
    params.translate = false;
    params.print_progress = false;
    params.print_timestamps = enableTimestamps;
    params.no_timestamps = !enableTimestamps;
    params.token_timestamps = enableTimestamps;
    params.thold_pt = 0.01f;
    params.thold_ptsum = 0.01f;
    params.max_len = 0;
    params.split_on_word = true;
    params.max_tokens = 0;
    
    int ret = whisper_full(ctx, params, samples.data(), samples.size());
    
    if (ret != 0) {
        return stringToJstring(env, "");
    }
    
    // Build result string with timestamps
    std::string result;
    int n_segments = whisper_full_n_segments(ctx);
    
    for (int i = 0; i < n_segments; ++i) {
        const char* text = whisper_full_get_segment_text(ctx, i);
        int64_t t0 = whisper_full_get_segment_t0(ctx, i);
        int64_t t1 = whisper_full_get_segment_t1(ctx, i);
        
        // Convert to seconds (whisper.cpp uses centiseconds)
        double start_sec = t0 / 100.0;
        double end_sec = t1 / 100.0;
        
        if (enableTimestamps) {
            result += "[" + std::to_string(start_sec) + "->" + std::to_string(end_sec) + "] ";
        }
        result += text;
        result += "\n";
    }
    
    return stringToJstring(env, result);
}

// ============================================================================
// Streaming transcription simulation (window-based)
// ============================================================================

extern "C" JNIEXPORT jobject JNICALL
Java_com_example_asrbenchmark_WhisperCppEngine_nativeTranscribeStreaming(JNIEnv* env, jclass clazz,
                                                                          jlong ctxPtr,
                                                                          jfloatArray audioData,
                                                                          jint sampleRate,
                                                                          jint windowSizeMs,
                                                                          jint overlapMs,
                                                                          jobject listener) {
    struct whisper_context* ctx = reinterpret_cast<struct whisper_context*>(ctxPtr);
    if (!ctx) {
        return nullptr;
    }
    
    std::vector<float> samples = jfloatArrayToVector(env, audioData);
    if (samples.empty()) {
        return nullptr;
    }
    
    // Get listener class and method IDs
    jclass listenerClass = env->GetObjectClass(listener);
    jmethodID onSegmentMethod = env->GetMethodID(listenerClass, "onSegment", "(Ljava/lang/String;DDI)V");
    jmethodID onProgressMethod = env->GetMethodID(listenerClass, "onProgress", "(FI)V");
    jmethodID onErrorMethod = env->GetMethodID(listenerClass, "onError", "(Ljava/lang/String;)V");
    
    if (!onSegmentMethod || !onProgressMethod || !onErrorMethod) {
        return nullptr;
    }
    
    // Convert window/overlap to samples (assuming 16kHz)
    int windowSamples = (windowSizeMs * 16000) / 1000;
    int overlapSamples = (overlapMs * 16000) / 1000;
    int stepSamples = windowSamples - overlapSamples;
    
    if (stepSamples <= 0) stepSamples = windowSamples;
    
    int totalSamples = samples.size();
    int numWindows = (totalSamples + stepSamples - 1) / stepSamples;
    
    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "es";
    params.translate = false;
    params.print_progress = false;
    params.print_timestamps = true;
    params.no_timestamps = false;
    params.token_timestamps = true;
    params.thold_pt = 0.01f;
    params.thold_ptsum = 0.01f;
    params.split_on_word = true;
    
    for (int w = 0; w < numWindows; ++w) {
        int start = w * stepSamples;
        int end = std::min(start + windowSamples, totalSamples);
        int windowLen = end - start;
        
        if (windowLen < 1600) {  // Less than 100ms, skip
            continue;
        }
        
        // Extract window
        std::vector<float> window(windowLen);
        std::copy(samples.begin() + start, samples.begin() + end, window.begin());
        
        // Process window
        int ret = whisper_full(ctx, params, window.data(), windowLen);
        
        if (ret == 0) {
            int n_segments = whisper_full_n_segments(ctx);
            for (int i = 0; i < n_segments; ++i) {
                const char* text = whisper_full_get_segment_text(ctx, i);
                int64_t t0 = whisper_full_get_segment_t0(ctx, i);
                int64_t t1 = whisper_full_get_segment_t1(ctx, i);
                
                double startSec = (start + t0) / 16000.0;
                double endSec = (start + t1) / 16000.0;
                
                jstring jtext = stringToJstring(env, text);
                env->CallVoidMethod(listener, onSegmentMethod, jtext, startSec, endSec, w);
                env->DeleteLocalRef(jtext);
            }
        }
        
        // Report progress
        float progress = static_cast<float>(w + 1) / numWindows * 100.0f;
        env->CallVoidMethod(listener, onProgressMethod, progress, w);
        
        // Check for cancellation (could add a flag checked here)
    }
    
    return nullptr;
}