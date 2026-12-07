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
import java.util.concurrent.TimeUnit

// Import sherpa-onnx Java API from AAR
// These classes are provided by the sherpa-onnx AAR (com.k2fsa:sherpa-onnx)
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OfflineStream
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.ModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizerResult

class SherpaOnnxEngine(private val context: Context) : AsrEngine {
    private var onlineRecognizer: OnlineRecognizer? = null
    private var offlineRecognizer: OfflineRecognizer? = null
    private var isInitialized = false
    private var isStreamingMode = false
    
    companion object {
        private const val TAG = "SherpaOnnxEngine"
        // Native libraries are loaded automatically by the AAR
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
                        IllegalArgumentException("Missing model files in $modelPath (need encoder.onnx, decoder.onnx, joiner.onnx, tokens.txt)")
                    )
                }
                
                val startTime = System.nanoTime()
                
                // Configure feature extraction
                val featConfig = FeatureConfig().apply {
                    samplingRate = 16000
                }
                
                // Configure model
                val modelConfig = ModelConfig().apply {
                    this.encoder = encoder.absolutePath
                    this.decoder = decoder.absolutePath
                    this.joiner = joiner.absolutePath
                    this.tokens = tokens.absolutePath
                    // numThreads = 4  // Set via config
                }
                
                // Create online recognizer for streaming
                val onlineConfig = OnlineRecognizerConfig().apply {
                    this.featConfig = featConfig
                    this.modelConfig = modelConfig
                    decodingMethod = "greedy_search"
                    // maxActivePaths = 4
                }
                
                onlineRecognizer = OnlineRecognizer(onlineConfig)
                
                // Create offline recognizer for batch
                val offlineConfig = OfflineRecognizerConfig().apply {
                    this.featConfig = featConfig
                    this.modelConfig = modelConfig
                    decodingMethod = "greedy_search"
                }
                
                offlineRecognizer = OfflineRecognizer(offlineConfig)
                
                val initTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                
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
            if (!isInitialized || offlineRecognizer == null) {
                return@withContext Result.failure(IllegalStateException("Engine not initialized"))
            }
            
            val startTime = System.nanoTime()
            
            try {
                val audioData = loadAudioFile(audioPath)
                val audioDurationSec = audioData.size / 16000.0
                
                // Create offline stream and process
                val stream: OfflineStream = offlineRecognizer!!.createStream()
                stream.acceptWaveform(16000, audioData)
                offlineRecognizer!!.decode(stream)
                
                val result = offlineRecognizer!!.getResult(stream)
                val resultJson = resultToJson(result)
                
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
            if (!isInitialized || onlineRecognizer == null) {
                return@withContext Result.failure(IllegalStateException("Engine not initialized"))
            }
            
            val startTime = System.nanoTime()
            
            try {
                val audioData = loadAudioFile(audioPath)
                val audioDurationSec = audioData.size / 16000.0
                
                val streamingListener = StreamingListenerWrapper(listener)
                
                // Process audio in chunks for streaming
                val chunkSizeSamples = (config.chunkSizeMs * 16) // 16kHz = 16 samples per ms
                var offset = 0
                
                val stream: OnlineStream = onlineRecognizer!!.createStream()
                
                while (offset < audioData.size) {
                    val end = min(offset + chunkSizeSamples, audioData.size)
                    val chunk = audioData.copyOfRange(offset, end)
                    
                    stream.acceptWaveform(16000, chunk)
                    
                    // Process while ready
                    while (onlineRecognizer!!.isReady(stream)) {
                        onlineRecognizer!!.decode(stream)
                    }
                    
                    // Get partial result
                    val result = onlineRecognizer!!.getResult(stream)
                    if (result.text.isNotBlank()) {
                        // Note: OnlineRecognizerResult may not have timestamps in all versions
                        // This is a simplified approach
                        streamingListener.onSegment(result.text, 0.0, 0.0, result.isEndpoint)
                    }
                    
                    offset = end
                    
                    // Report progress
                    val progress = (offset.toFloat() / audioData.size) * 100
                    listener.onProgress(progress, streamingListener.collectedSegments.size)
                }
                
                // Final decode
                stream.inputFinished()
                while (onlineRecognizer!!.isReady(stream)) {
                    onlineRecognizer!!.decode(stream)
                }
                val finalResult = onlineRecognizer!!.getResult(stream)
                if (finalResult.text.isNotBlank()) {
                    streamingListener.onSegment(finalResult.text, 0.0, 0.0, true)
                }
                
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
            onlineRecognizer = null
            offlineRecognizer = null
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
        
        val shortBuffer = buffer.asShortBuffer()
        val floatArray = FloatArray(shortBuffer.remaining())
        for (i in floatArray.indices) {
            floatArray[i] = shortBuffer.get(i) / 32768.0f
        }
        return floatArray
    }
    
    private fun resultToJson(result: OnlineRecognizerResult): String {
        // Convert OnlineRecognizerResult to JSON string for parsing
        // This is a simplified conversion - actual implementation depends on API
        val segments = mutableListOf<Map<String, Any>>()
        // OnlineRecognizerResult typically has text and maybe timestamps
        // We'll create a single segment for the full result
        segments.add(mapOf(
            "t0" to 0.0,
            "t1" to 0.0,
            "text" to result.text
        ))
        
        return org.json.JSONObject(mapOf(
            "text" to result.text,
            "segments" to segments
        )).toString()
    }
    
    private fun parseTranscribeResult(json: String): Pair<String, List<Segment>> {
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
    
    // Inner class for progress callbacks
    inner class StreamingListenerWrapper(private val listener: SegmentListener) {
        var collectedSegments = mutableListOf<Segment>()
        var firstSegmentTimeMs: Long? = null
        
        fun onSegment(text: String, t0: Double, t1: Double, isEndpoint: Boolean) {
            if (firstSegmentTimeMs == null) {
                firstSegmentTimeMs = System.currentTimeMillis()
            }
            val segment = Segment(t0, t1, text)
            collectedSegments.add(segment)
            listener.onSegment(segment, collectedSegments.size.toFloat())
        }
    }
}