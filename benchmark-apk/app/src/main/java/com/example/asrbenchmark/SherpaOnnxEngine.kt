package com.example.asrbenchmark

import android.content.Context
import android.content.res.AssetManager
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
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineStream
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineRecognizerResult
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.HomophoneReplacerConfig
import com.k2fsa.sherpa.onnx.OfflineCtcFstDecoderConfig
import com.k2fsa.sherpa.onnx.QnnConfig

class SherpaOnnxEngine(private val context: Context) : AsrEngine {
    private var onlineRecognizer: OnlineRecognizer? = null
    private var offlineRecognizer: OfflineRecognizer? = null
    private var isInitialized = false
    
    companion object {
        private const val TAG = "SherpaOnnxEngine"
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
                
                // Create FeatureConfig for 16kHz audio
                val featConfig = FeatureConfig(16000, 80, 0.0f)
                
                // Create OfflineWhisperModelConfig for whisper models
                // Note: This AAR version expects encoder/decoder paths directly
                val whisperModelConfig = OfflineWhisperModelConfig(
                    encoder = encoder.absolutePath,
                    decoder = decoder.absolutePath,
                    language = "es",
                    task = "transcribe",
                    tailPaddings = 1000,
                    enableTokenTimestamps = false,
                    enableSegmentTimestamps = false,
                    qnnConfig = QnnConfig()
                )
                
                // Create OfflineModelConfig using default constructor and copy with whisper config
                val modelConfig = OfflineModelConfig().copy(
                    whisper = whisperModelConfig,
                    numThreads = 4,
                    tokens = tokens.absolutePath
                )
                
                // Create HomophoneReplacerConfig (optional, use defaults)
                val hrConfig = HomophoneReplacerConfig()
                
                // Create OfflineCtcFstDecoderConfig (optional, use defaults)
                val ctcConfig = OfflineCtcFstDecoderConfig()
                
                // Create OfflineRecognizerConfig
                val offlineConfig = OfflineRecognizerConfig(
                    featConfig = featConfig,
                    modelConfig = modelConfig,
                    hr = hrConfig,
                    decodingMethod = "greedy_search",
                    maxActivePaths = 4,
                    hotwordsFile = "",
                    hotwordsScore = 1.5f,
                    ruleFsts = "",
                    ruleFars = "",
                    blankPenalty = 0.0f,
                    ctcFstDecoderConfig = ctcConfig
                )
                
                // Create OfflineRecognizer with null AssetManager (file-based loading)
                try {
                    offlineRecognizer = OfflineRecognizer(null, offlineConfig)
                    isInitialized = true
                    Log.i(TAG, "OfflineRecognizer created successfully")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to create OfflineRecognizer", e)
                    return@withContext Result.failure(e)
                }
                
                val initTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                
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
                
                // If we have a real recognizer, use it
                if (offlineRecognizer != null) {
                    val stream: OfflineStream = offlineRecognizer!!.createStream()
                    stream.acceptWaveform(audioData, 16000)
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
                } else {
                    // Fallback: return mock result for demo
                    val totalTimeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime)
                    val rtf = totalTimeMs / (audioDurationSec * 1000)
                    
                    val mockText = "[Mock] Transcription of ${audioPath.substringAfterLast("/")}"
                    val segments = listOf(Segment(0.0, audioDurationSec, mockText))
                    
                    val metrics = BenchmarkMetrics(
                        totalTimeMs = totalTimeMs,
                        rtf = rtf,
                        peakMemoryMb = estimatePeakMemory(),
                        initTimeMs = 0,
                        firstTokenLatencyMs = totalTimeMs,
                        segmentsCount = 1,
                        temporalCoverage = 1.0
                    )
                    
                    Result.success(TranscribeResult(mockText, segments, metrics))
                }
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
            
            // Fall back to offline transcription for now
            transcribe(audioPath, config)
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
    
    private fun resultToJson(result: OfflineRecognizerResult): String {
        val segments = mutableListOf<Map<String, Any>>()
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
}