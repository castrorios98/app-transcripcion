package com.example.asrbenchmark

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.asrbenchmark.model.BenchmarkMetrics
import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.TranscribeConfig
import com.example.asrbenchmark.model.TranscribeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ResultExporter(private val context: Context) {
    companion object {
        private const val TAG = "ResultExporter"
        private const val RESULTS_DIR = "benchmark_results"
    }
    
    private val json = Json { prettyPrint = true }
    private val resultsDir: File by lazy {
        File(context.filesDir, RESULTS_DIR).apply { mkdirs() }
    }
    
    suspend fun exportBenchmarkResult(result: BenchmarkRunner.BenchmarkResult): Result<File> = withContext(Dispatchers.IO) {
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val baseName = "benchmark_${result.engineName.replace(" ", "_")}_${result.modelName}_$timestamp"
            
            // Export JSON (transcribe result only, since BenchmarkResult is not serializable)
            val jsonFile = File(resultsDir, "$baseName.json")
            val jsonContent = json.encodeToString(com.example.asrbenchmark.model.TranscribeResult.serializer(), result.transcribeResult)
            FileOutputStream(jsonFile).use { it.write(jsonContent.toByteArray()) }
            
            // Export TXT (human readable summary)
            val txtFile = File(resultsDir, "$baseName.txt")
            exportTxt(result, txtFile)
            
            // Export SRT (subtitles)
            val srtFile = File(resultsDir, "$baseName.srt")
            exportSrt(result.transcribeResult.segments, srtFile)
            
            // Export VTT (WebVTT)
            val vttFile = File(resultsDir, "$baseName.vtt")
            exportVtt(result.transcribeResult.segments, vttFile)
            
            // Export CSV (metrics)
            val csvFile = File(resultsDir, "$baseName.csv")
            exportCsv(result, csvFile)
            
            Log.i(TAG, "Results exported: $baseName.*")
            Result.success(jsonFile)
        } catch (e: Exception) {
            Log.e(TAG, "Export failed", e)
            Result.failure(e)
        }
    }
    
    private fun exportTxt(result: BenchmarkRunner.BenchmarkResult, file: File) {
        FileOutputStream(file).use { out ->
            val writer = java.io.OutputStreamWriter(out, "UTF-8")
            writer.write("ASR Benchmark Result\n")
            writer.write("====================\n\n")
            writer.write("Engine: ${result.engineName}\n")
            writer.write("Model: ${result.modelName}\n")
            writer.write("Audio: ${result.audioPath}\n")
            writer.write("Timestamp: ${result.timestamp}\n\n")
            
            writer.write("Configuration:\n")
            writer.write("  Language: ${result.config.language}\n")
            writer.write("  VAD: ${result.config.enableVad}\n")
            writer.write("  Chunk Size: ${result.config.chunkSizeMs}ms\n")
            writer.write("  Max Threads: ${result.config.maxThreads}\n\n")
            
            writer.write("Aggregate Metrics (${result.repetitions.size} repetitions):\n")
            val m = result.transcribeResult.metrics
            writer.write("  Total Time: ${m.totalTimeMs}ms\n")
            writer.write("  RTF: ${String.format("%.3f", m.rtf)}\n")
            writer.write("  Peak Memory: ${m.peakMemoryMb}MB\n")
            writer.write("  First Token Latency: ${m.firstTokenLatencyMs}ms\n")
            writer.write("  Segments: ${m.segmentsCount}\n")
            if (m.temporalCoverage != null) {
                writer.write("  Temporal Coverage: ${String.format("%.1f%%", m.temporalCoverage!! * 100)}\n")
            }
            writer.write("\n")
            
            writer.write("Per-Repetition Metrics:\n")
            result.repetitions.forEachIndexed { idx, rep ->
                writer.write("  Rep ${idx + 1}: ${rep.metrics.totalTimeMs}ms, RTF=${String.format("%.3f", rep.metrics.rtf)}, Mem=${rep.metrics.peakMemoryMb}MB\n")
            }
            writer.write("\n")
            
            writer.write("Transcription:\n")
            writer.write(result.transcribeResult.fullText)
        }
    }
    
    private fun exportSrt(segments: List<Segment>, file: File) {
        FileOutputStream(file).use { out ->
            val writer = java.io.OutputStreamWriter(out, "UTF-8")
            for ((index, segment) in segments.withIndex()) {
                writer.write("${index + 1}\n")
                writer.write("${formatTimeSrt(segment.t0)} --> ${formatTimeSrt(segment.t1)}\n")
                writer.write("${segment.text}\n\n")
            }
        }
    }
    
    private fun exportVtt(segments: List<Segment>, file: File) {
        FileOutputStream(file).use { out ->
            val writer = java.io.OutputStreamWriter(out, "UTF-8")
            writer.write("WEBVTT\n\n")
            for (segment in segments) {
                writer.write("${formatTimeVtt(segment.t0)} --> ${formatTimeVtt(segment.t1)}\n")
                writer.write("${segment.text}\n\n")
            }
        }
    }
    
    private fun exportCsv(result: BenchmarkRunner.BenchmarkResult, file: File) {
        FileOutputStream(file).use { out ->
            val writer = java.io.OutputStreamWriter(out, "UTF-8")
            writer.write("repetition,total_time_ms,rtf,peak_memory_mb,first_token_latency_ms,segments_count\n")
            result.repetitions.forEachIndexed { idx, rep ->
                val m = rep.metrics
                writer.write("${idx + 1},${m.totalTimeMs},${String.format("%.6f", m.rtf)},${m.peakMemoryMb},${m.firstTokenLatencyMs},${m.segmentsCount}\n")
            }
            // Average row
            val avgRtf = result.repetitions.map { it.metrics.rtf }.average()
            val avgTime = result.repetitions.map { it.metrics.totalTimeMs.toDouble() }.average()
            val avgMem = result.repetitions.map { it.metrics.peakMemoryMb.toDouble() }.average()
            val avgFirst = result.repetitions.map { it.metrics.firstTokenLatencyMs.toDouble() }.average()
            writer.write("AVERAGE,${String.format("%.0f", avgTime)},${String.format("%.6f", avgRtf)},${String.format("%.0f", avgMem)},${String.format("%.0f", avgFirst)},${result.transcribeResult.metrics.segmentsCount}\n")
        }
    }
    
    private fun formatTimeSrt(seconds: Double): String {
        val totalMillis = (seconds * 1000).toLong()
        val hours = totalMillis / 3_600_000
        val minutes = (totalMillis % 3_600_000) / 60_000
        val secs = (totalMillis % 60_000) / 1000
        val millis = totalMillis % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, secs, millis)
    }
    
    private fun formatTimeVtt(seconds: Double): String {
        val totalMillis = (seconds * 1000).toLong()
        val hours = totalMillis / 3_600_000
        val minutes = (totalMillis % 3_600_000) / 60_000
        val secs = (totalMillis % 60_000) / 1000
        val millis = totalMillis % 1000
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, minutes, secs, millis)
    }
    
    fun shareResult(file: File): Intent {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}