package com.example.asrbenchmark.model

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

@Serializable
@Keep
data class Segment(
    val t0: Double,
    val t1: Double,
    val text: String,
    val words: List<WordTimestamp>? = null
)

@Serializable
@Keep
data class WordTimestamp(
    val word: String,
    val start: Double,
    val end: Double,
    val probability: Float = 1.0f
)

@Serializable
@Keep
data class TranscribeConfig(
    val language: String = "es",
    val enableVad: Boolean = true,
    val chunkSizeMs: Int = 500,
    val maxThreads: Int = 4,
    val checkpointEvery: Int = 10,
    val windowSizeMs: Int = 30000,
    val overlapMs: Int = 2000
)

@Serializable
@Keep
data class BenchmarkMetrics(
    val totalTimeMs: Long,
    val rtf: Double,
    val peakMemoryMb: Long,
    val initTimeMs: Long,
    val firstTokenLatencyMs: Long,
    val segmentsCount: Int,
    val wer: Double? = null,
    val cer: Double? = null,
    val nameErrorRate: Double? = null,
    val temporalCoverage: Double? = null,
    val avgTimestampDriftStartSec: Double? = null,
    val avgTimestampDriftEndSec: Double? = null
)

@Serializable
@Keep
data class TranscribeResult(
    val fullText: String,
    val segments: List<Segment>,
    val metrics: BenchmarkMetrics
)

@Serializable
@Keep
data class Checkpoint(
    val version: Int = 1,
    val audioPath: String,
    val audioDurationSec: Double,
    val engine: String,
    val model: String,
    val config: TranscribeConfig,
    val progress: CheckpointProgress,
    val results: List<Segment>,
    val sha256Audio: String,
    val createdAt: String
)

@Serializable
@Keep
data class CheckpointProgress(
    val processedSegments: Int,
    val totalSegments: Int,
    val lastTimestampSec: Double,
    val percent: Double
)

@Serializable
@Keep
data class ProgressSnapshot(
    val segmentIndex: Int,
    val segmentT0: Double,
    val segmentT1: Double,
    val percent: Double,
    val elapsedSec: Double,
    val etaSec: Double,
    val rtf: Double
)

@Serializable
@Keep
data class ModelSpec(
    val name: String,
    val url: String,
    val sha256: String,
    val destination: String,
    val license: String,
    val sizeBytes: Long
)