package com.example.asrbenchmark

import android.content.Context
import android.util.Log
import com.example.asrbenchmark.model.BenchmarkMetrics
import com.example.asrbenchmark.model.Checkpoint
import com.example.asrbenchmark.model.ProgressSnapshot
import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.TranscribeConfig
import com.example.asrbenchmark.model.TranscribeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class BenchmarkRunner(private val context: Context) {
    private val _state = MutableStateFlow<BenchmarkState>(BenchmarkState.Idle)
    val state = _state.asStateFlow()
    
    private var currentEngine: AsrEngine? = null
    private var currentConfig: TranscribeConfig? = null
    private var currentAudioPath: String? = null
    private var benchmarkJob: kotlinx.coroutines.Job? = null
    
    sealed interface BenchmarkState {
        data class Idle : BenchmarkState
        data class Initializing(val engineName: String) : BenchmarkState
        data class Running(val progress: ProgressSnapshot) : BenchmarkState
        data class Completed(val result: BenchmarkResult) : BenchmarkState
        data class Failed(val error: String) : BenchmarkState
        data class Cancelled(val checkpoint: Checkpoint?) : BenchmarkState
    }
    
    data class BenchmarkResult(
        val engineName: String,
        val modelName: String,
        val audioPath: String,
        val config: TranscribeConfig,
        val transcribeResult: TranscribeResult,
        val repetitions: List<TranscribeResult>,
        val timestamp: String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())
    )
    
    fun startBenchmark(
        engineType: EngineType,
        modelName: String,
        audioPath: String,
        config: TranscribeConfig,
        repetitions: Int = 3
    ) {
        if (benchmarkJob?.isActive == true) {
            Log.w("BenchmarkRunner", "Benchmark already running")
            return
        }
        
        currentConfig = config
        currentAudioPath = audioPath
        
        benchmarkJob = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            _state.value = BenchmarkState.Initializing(engineType.displayName)
            
            // Create engine
            currentEngine = when (engineType) {
                EngineType.WHISPER_CPP, EngineType.WHISPER_CPP_STREAMING -> WhisperCppEngine(context)
                EngineType.SHERPA_ONNX_STREAMING, EngineType.SHERPA_ONNX_OFFLINE -> SherpaOnnxEngine(context)
            }
            
            val engine = currentEngine!!
            val modelPath = getModelPath(modelName)
            
            val initResult = engine.initialize(modelPath)
            if (initResult.isFailure) {
                _state.value = BenchmarkState.Failed(initResult.exceptionOrNull()?.message ?: "Init failed")
                return@launch
            }
            
            val repetitionResults = mutableListOf<TranscribeResult>()
            
            for (rep in 1..repetitions) {
                if (!benchmarkJob!!.isActive) break
                
                val useStreaming = engineType == EngineType.WHISPER_CPP_STREAMING || 
                                   engineType == EngineType.SHERPA_ONNX_STREAMING
                
                val result = if (useStreaming) {
                    runStreamingBenchmark(engine, audioPath, config)
                } else {
                    runOfflineBenchmark(engine, audioPath, config)
                }
                
                if (result.isSuccess) {
                    repetitionResults.add(result.getOrThrow())
                    
                    // Report progress
                    val lastResult = result.getOrThrow()
                    val progress = ProgressSnapshot(
                        segmentIndex = lastResult.segments.lastIndex,
                        segmentT0 = lastResult.segments.lastOrNull()?.t0 ?: 0.0,
                        segmentT1 = lastResult.segments.lastOrNull()?.t1 ?: 0.0,
                        percent = (rep.toDouble() / repetitions) * 100,
                        elapsedSec = lastResult.metrics.totalTimeMs / 1000.0,
                        etaSec = (lastResult.metrics.totalTimeMs / rep) * (repetitions - rep) / 1000.0,
                        rtf = lastResult.metrics.rtf
                    )
                    _state.value = BenchmarkState.Running(progress)
                } else {
                    _state.value = BenchmarkState.Failed(result.exceptionOrNull()?.message ?: "Repetition $rep failed")
                    return@launch
                }
            }
            
            // Compute aggregate metrics
            if (repetitionResults.isNotEmpty()) {
                val avgRtf = repetitionResults.map { it.metrics.rtf }.average()
                val avgTime = repetitionResults.map { it.metrics.totalTimeMs.toDouble() }.average().toLong()
                val avgFirstToken = repetitionResults.map { it.metrics.firstTokenLatencyMs.toDouble() }.average().toLong()
                val avgMemory = repetitionResults.map { it.metrics.peakMemoryMb.toDouble() }.average().toLong()
                
                val aggregateMetrics = BenchmarkMetrics(
                    totalTimeMs = avgTime,
                    rtf = avgRtf,
                    peakMemoryMb = avgMemory,
                    initTimeMs = 0,
                    firstTokenLatencyMs = avgFirstToken,
                    segmentsCount = repetitionResults[0].segments.size,
                    wer = null, // Would need reference
                    cer = null,
                    nameErrorRate = null,
                    temporalCoverage = 1.0
                )
                
                val finalResult = TranscribeResult(
                    fullText = repetitionResults[0].fullText,
                    segments = repetitionResults[0].segments,
                    metrics = aggregateMetrics
                )
                
                val benchmarkResult = BenchmarkResult(
                    engineName = engineType.displayName,
                    modelName = modelName,
                    audioPath = audioPath,
                    config = config,
                    transcribeResult = finalResult,
                    repetitions = repetitionResults
                )
                
                _state.value = BenchmarkState.Completed(benchmarkResult)
            } else {
                _state.value = BenchmarkState.Failed("No successful repetitions")
            }
        }
    }
    
    private suspend fun runOfflineBenchmark(
        engine: AsrEngine,
        audioPath: String,
        config: TranscribeConfig
    ): Result<TranscribeResult> = withContext(Dispatchers.IO) {
        engine.transcribe(audioPath, config)
    }
    
    private suspend fun runStreamingBenchmark(
        engine: AsrEngine,
        audioPath: String,
        config: TranscribeConfig
    ): Result<TranscribeResult> = withContext(Dispatchers.IO) {
        // For streaming, we need to collect segments via listener
        // This is a simplified version - real implementation would use suspendCancellableCoroutine
        engine.transcribeStreaming(audioPath, config, object : SegmentListener {
            override fun onSegment(segment: Segment, progress: Float) {
                // Progress reported via state flow
            }
            override fun onProgress(percent: Float, currentSegment: Int) {}
            override fun onError(error: Throwable) {}
        })
    }
    
    fun cancel() {
        benchmarkJob?.cancel()
        currentEngine?.shutdown()
        _state.value = BenchmarkState.Cancelled(null)
    }
    
    private fun getModelPath(modelName: String): String {
        // Models stored in app internal storage
        return File(context.filesDir, "models/$modelName").absolutePath
    }
}