package com.example.asrbenchmark

import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.TranscribeConfig
import com.example.asrbenchmark.model.TranscribeResult
import kotlinx.coroutines.flow.Flow

interface AsrEngine {
    suspend fun initialize(modelPath: String): Result<Unit>
    suspend fun transcribe(audioPath: String, config: TranscribeConfig): Result<TranscribeResult>
    suspend fun transcribeStreaming(
        audioPath: String,
        config: TranscribeConfig,
        listener: SegmentListener
    ): Result<TranscribeResult>
    fun shutdown()
    val engineName: String
    val supportedModels: List<String>
}

interface SegmentListener {
    fun onSegment(segment: Segment, progress: Float)
    fun onProgress(percent: Float, currentSegment: Int)
    fun onError(error: Throwable)
}

enum class EngineType(val id: String, val displayName: String) {
    WHISPER_CPP("whisper_cpp", "whisper.cpp (offline)"),
    WHISPER_CPP_STREAMING("whisper_cpp_streaming", "whisper.cpp (windowed streaming)"),
    SHERPA_ONNX_STREAMING("sherpa_onnx_streaming", "sherpa-onnx (streaming)"),
    SHERPA_ONNX_OFFLINE("sherpa_onnx_offline", "sherpa-onnx (offline)")
}