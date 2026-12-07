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
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class WhisperCppEngine(private val context: Context) : AsrEngine {
    private var nativeContext: Long = 0
    private var isInitialized = false
    
    companion object {
        private const val TAG = "WhisperCppEngine"
        init {
            try {
                System.loadLibrary("whisper_jni")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load whisper_jni library", e)
            }
        }
    }
    
    override val engineName = "whisper.cpp"
    override val supportedModels = listOf("ggml-base-q5_0.bin", "ggml-tiny-q5_0.bin")
    
    override suspend fun initialize(modelPath: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val modelFile = File(modelPath)
                if (!modelFile.exists()) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Model file not found: $modelPath")
                    )
                }
                
                val startTime = System.nanoTime()
                nativeContext = nativeInit(modelPath)
                val initTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                
                if (nativeContext == 0L) {
                    return@withContext Result.failure(
                        RuntimeException("Failed to initialize whisper.cpp context")
                    )
                }
                
                isInitialized = true
                Log.i(TAG, "whisper.cpp initialized in ${initTimeMs}ms")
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
                // Load audio file (WAV/PCM 16kHz 16-bit mono)
                val audioData = loadAudioFile(audioPath)
                val audioDurationSec = audioData.size / 16000.0
                
                // Run transcription
                val resultJson = nativeTranscribe(
                    nativeContext,
                    audioData,
                    16000,
                    true  // enable timestamps
                )
                
                val totalTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                val rtf = totalTimeMs / (audioDurationSec * 1000)
                
                // Parse result
                val (fullText, segments) = parseTranscribeResult(resultJson)
                
                val metrics = BenchmarkMetrics(
                    totalTimeMs = totalTimeMs,
                    rtf = rtf,
                    peakMemoryMb = estimatePeakMemory(),
                    initTimeMs = 0, // Would need separate measurement
                    firstTokenLatencyMs = totalTimeMs, // Batch mode: first token = full result
                    segmentsCount = segments.size,
                    temporalCoverage = 1.0 // Offline processes entire audio
                )
                
                Result.success(TranscribeResult(fullText, segments, metrics))
            } catch (e: Exception) {
                Log.e(TAG, "Transcription failed", e)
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
                
                // Create streaming listener wrapper
                val streamingListener = StreamingListenerWrapper(listener)
                
                // Run windowed streaming transcription
                nativeTranscribeStreaming(
                    nativeContext,
                    audioData,
                    16000,
                    config.windowSizeMs,
                    config.overlapMs,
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
        if (isInitialized && nativeContext != 0L) {
            nativeFree(nativeContext)
            nativeContext = 0
            isInitialized = false
        }
    }
    
    private fun loadAudioFile(path: String): FloatArray {
        val file = File(path)
        val fis = FileInputStream(file)
        val channel = fis.channel
        val size = channel.size()
        val buffer = ByteBuffer.allocate(size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        channel.read(buffer)
        fis.close()
        
        // Convert 16-bit PCM to float (-1.0 to 1.0)
        val shortBuffer = buffer.asShortBuffer()
        val floatArray = FloatArray(shortBuffer.remaining())
        for (i in floatArray.indices) {
            floatArray[i] = shortBuffer.get(i) / 32768.0f
        }
        return floatArray
    }
    
    private fun parseTranscribeResult(json: String): Pair<String, List<Segment>> {
        // Simple parser for "[t0->t1] text\n" format
        val segments = mutableListOf<Segment>()
        val lines = json.lines()
        val textBuilder = StringBuilder()
        
        for (line in lines) {
            if (line.isBlank()) continue
            
            var t0 = 0.0
            var t1 = 0.0
            var text = line
            
            if (line.startsWith("[")) {
                val endBracket = line.indexOf("]")
                if (endBracket > 0) {
                    val timestampPart = line.substring(1, endBracket)
                    val parts = timestampPart.split("->")
                    if (parts.size == 2) {
                        t0 = parts[0].toDoubleOrNull() ?: 0.0
                        t1 = parts[1].toDoubleOrNull() ?: 0.0
                    }
                    text = line.substring(endBracket + 1).trim()
                }
            }
            
            if (text.isNotBlank()) {
                segments.add(Segment(t0, t1, text))
                textBuilder.append(text).append(" ")
            }
        }
        
        return Pair(textBuilder.toString().trim(), segments)
    }
    
    private fun estimatePeakMemory(): Long {
        // Rough estimate: model ~50MB + audio buffer + workspace
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
    }
    
    // Native method declarations
    external fun nativeInit(modelPath: String): Long
    external fun nativeFree(ctxPtr: Long)
    external fun nativeTranscribe(
        ctxPtr: Long,
        audioData: FloatArray,
        sampleRate: Int,
        enableTimestamps: Boolean
    ): String
    external fun nativeTranscribeStreaming(
        ctxPtr: Long,
        audioData: FloatArray,
        sampleRate: Int,
        windowSizeMs: Int,
        overlapMs: Int,
        listener: StreamingListenerWrapper
    )
    
    // Inner class for JNI callback
    class StreamingListenerWrapper(private val listener: SegmentListener) {
        var collectedSegments = mutableListOf<Segment>()
        var firstSegmentTimeMs: Long? = null
        private var segmentIndex = 0
        
        @Suppress("UNUSED_PARAMETER")
        fun onSegment(text: String, t0: Double, t1: Double, windowIndex: Int) {
            if (firstSegmentTimeMs == null) {
                firstSegmentTimeMs = System.currentTimeMillis()
            }
            val segment = Segment(t0, t1, text)
            collectedSegments.add(segment)
            listener.onSegment(segment, (segmentIndex / 100.0f) * 100) // Rough progress
            segmentIndex++
        }
        
        @Suppress("UNUSED_PARAMETER")
        fun onProgress(percent: Float, windowIndex: Int) {
            listener.onProgress(percent, windowIndex)
        }
        
        @Suppress("UNUSED_PARAMETER")
        fun onError(errorMsg: String) {
            listener.onError(RuntimeException(errorMsg))
        }
    }
}