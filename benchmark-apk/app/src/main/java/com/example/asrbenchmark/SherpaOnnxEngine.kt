package com.example.asrbenchmark

import android.content.Context
import android.util.Log
import com.example.asrbenchmark.model.BenchmarkMetrics
import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.TranscribeConfig
import com.example.asrbenchmark.model.TranscribeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class SherpaOnnxEngine(private val context: Context) : AsrEngine {
    private var recognizer: Any? = null  // OnlineRecognizer or OfflineRecognizer
    private var isInitialized = false
    private var isStreaming = false
    
    companion object {
        private const val TAG = "SherpaOnnxEngine"
        // Load sherpa-onnx native library (comes from AAR)
        init {
            try {
                System.loadLibrary("sherpa-onnx-jni")
                System.loadLibrary("onnxruntime")
                System.loadLibrary("sherpa-onnx")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load sherpa-onnx libraries", e)
            }
        }
    }
    
    override val engineName = "sherpa-onnx"
    override val supportedModels = listOf(
        "whisper-base-int8",
        "whisper-tiny-int8",
        "whisper-small-int8",
        "zipformer",
        "paraformer"
    )
    
    override suspend fun initialize(modelPath: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val modelDir = File(modelPath)
                if (!modelDir.exists() || !modelDir.isDirectory) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Model directory not found: $modelPath")
                    )
                }
                
                val encoder = File(modelDir, "encoder.onnx")
                val decoder = File(modelDir, "decoder.onnx")
                val joiner = File(modelDir, "joiner.onnx")
                val tokens = File(modelDir, "tokens.txt")
                
                if (!encoder.exists() || !decoder.exists() || !joiner.exists() || !tokens.exists()) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Missing model files in $modelPath")
                    )
                }
                
                val startTime = System.nanoTime()
                
                // Initialize sherpa-onnx recognizer
                // This uses JNI to call into sherpa-onnx C API
                val initResult = nativeInit(
                    encoder.absolutePath,
                    decoder.absolutePath,
                    joiner.absolutePath,
                    tokens.absolutePath,
                    "greedy_search",
                    1  // num_threads
                )
                
                val initTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                
                if (initResult != 0) {
                    return@withContext Result.failure(
                        RuntimeException("Failed to initialize sherpa-onnx recognizer")
                    )
                }
                
                isInitialized = true
                Log.i(TAG, "sherpa-onnx initialized in ${initTimeMs}ms")
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Initialization failed", e)
                Result.failure(e)
            }
        }
    }
    
    override suspend fun transcribe(
        audioPath: String,
        config: TranscribeConfig
    ): Result<TranscribeResult> {
        return withContext(Dispatchers.IO) {
            if (!isInitialized) {
                return@withContext Result.failure(IllegalStateException("Engine not initialized"))
            }
            
            val startTime = System.nanoTime()
            
            try {
                val audioData = loadAudioFile(audioPath)
                val audioDurationSec = audioData.size / 16000.0
                
                // For offline mode, create offline stream and decode
                val resultJson = nativeTranscribeOffline(audioData, 16000)
                
                val totalTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                val rtf = totalTimeMs / (audioDurationSec * 1000)
                
                val (fullText, segments) = parseTranscribeResult(resultJson)
                
                val metrics = BenchmarkMetrics(
                    totalTimeMs = totalTimeMs,
                    rtf = rtf,
                    peakMemoryMb = estimatePeakMemory(),
                    initTimeMs = 0,
                    firstTokenLatencyMs = totalTimeMs,
                    segmentsCount = segments.size,
                    temporalCoverage = 1.0
                )
                
                Result.success(TranscribeResult(fullText, segments, metrics))
            } catch (e: Exception) {
                Log.e(TAG, "Offline transcription failed", e)
                Result.failure(e)
            }
        }
    }
    
    override suspend fun transcribeStreaming(
        audioPath: String,
        config: TranscribeConfig,
        listener: SegmentListener
    ): Result<TranscribeResult> {
        return withContext(Dispatchers.IO) {
            if (!isInitialized) {
                return@withContext Result.failure(IllegalStateException("Engine not initialized"))
            }
            
            val startTime = System.nanoTime()
            
            try {
                val audioData = loadAudioFile(audioPath)
                val audioDurationSec = audioData.size / 16000.0
                
                val streamingListener = StreamingListenerWrapper(listener)
                
                // Run streaming transcription with chunk size from config
                nativeTranscribeStreaming(
                    audioData,
                    16000,
                    config.chunkSizeMs,
                    streamingListener
                )
                
                val totalTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                val rtf = totalTimeMs / (audioDurationSec * 1000)
                
                val segments = streamingListener.collectedSegments
                val fullText = segments.joinToString(" ") { it.text }
                
                val metrics = BenchmarkMetrics(
                    totalTimeMs = totalTimeMs,
                    rtf = rtf,
                    peakMemoryMb = estimatePeakMemory(),
                    initTimeMs = 0,
                    firstTokenLatencyMs = streamingListener.firstSegmentTimeMs ?: totalTimeMs,
                    segmentsCount = segments.size,
                    temporalCoverage = 1.0
                )
                
                Result.success(TranscribeResult(fullText, segments, metrics))
            } catch (e: Exception) {
                Log.e(TAG, "Streaming transcription failed", e)
                Result.failure(e)
            }
        }
    }
    
    override fun shutdown() {
        if (isInitialized) {
            nativeFree()
            isInitialized = false
        }
    }
    
    private fun loadAudioFile(path: String): FloatArray {
        val file = File(path)
        val fis = java.io.FileInputStream(file)
        val channel = fis.channel
        val size = channel.size()
        val buffer = java.nio.ByteBuffer.allocate(size.toInt()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        channel.read(buffer)
        fis.close()
        
        val shortBuffer = buffer.asShortBuffer()
        val floatArray = FloatArray(shortBuffer.remaining())
        for (i in floatArray.indices) {
            floatArray[i] = shortBuffer.get(i) / 32768.0f
        }
        return floatArray
    }
    
    private fun parseTranscribeResult(json: String): Pair<String, List<Segment>> {
        // Parse sherpa-onnx JSON output format
        // Expected: {"text": "...", "segments": [{"t0": 0.0, "t1": 1.0, "text": "..."}, ...]}
        val segments = mutableListOf<Segment>()
        var fullText = ""
        
        try {
            val jsonObj = org.json.JSONObject(json)
            fullText = jsonObj.optString("text", "")
            
            val segmentsArray = jsonObj.optJSONArray("segments")
            if (segmentsArray != null) {
                for (i in 0 until segmentsArray.length()) {
                    val segObj = segmentsArray.getJSONObject(i)
                    val t0 = segObj.optDouble("t0", 0.0)
                    val t1 = segObj.optDouble("t1", 0.0)
                    val text = segObj.optString("text", "")
                    if (text.isNotBlank()) {
                        segments.add(Segment(t0, t1, text))
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse JSON result, using raw text")
            fullText = json
        }
        
        return Pair(fullText, segments)
    }
    
    private fun estimatePeakMemory(): Long {
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
    }
    
    // Native method declarations (JNI to sherpa-onnx C API)
    external fun nativeInit(
        encoderPath: String,
        decoderPath: String,
        joinerPath: String,
        tokensPath: String,
        decodingMethod: String,
        numThreads: Int
    ): Int
    
    external fun nativeFree()
    
    external fun nativeTranscribeOffline(audioData: FloatArray, sampleRate: Int): String
    
    external fun nativeTranscribeStreaming(
        audioData: FloatArray,
        sampleRate: Int,
        chunkSizeMs: Int,
        listener: StreamingListenerWrapper
    )
    
    // Inner class for JNI callback
    class StreamingListenerWrapper(private val listener: SegmentListener) {
        var collectedSegments = mutableListOf<Segment>()
        var firstSegmentTimeMs: Long? = null
        
        @Suppress("UNUSED_PARAMETER")
        fun onSegment(text: String, t0: Double, t1: Double, isEndpoint: Boolean) {
            if (firstSegmentTimeMs == null) {
                firstSegmentTimeMs = System.currentTimeMillis()
            }
            val segment = Segment(t0, t1, text)
            collectedSegments.add(segment)
            // Progress not directly available in streaming, estimate from segments
            listener.onSegment(segment, collectedSegments.size.toFloat())
        }
        
        @Suppress("UNUSED_PARAMETER")
        fun onProgress(percent: Float) {
            listener.onProgress(percent, collectedSegments.size)
        }
        
        @Suppress("UNUSED_PARAMETER")
        fun onError(errorMsg: String) {
            listener.onError(RuntimeException(errorMsg))
        }
    }
}