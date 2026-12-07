package com.example.asrbenchmark

import com.example.asrbenchmark.model.BenchmarkMetrics
import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.TranscribeConfig
import com.example.asrbenchmark.model.TranscribeResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BenchmarkRunnerTest {

    @Test
    fun testBenchmarkMetricsCalculation() {
        val metrics1 = BenchmarkMetrics(
            totalTimeMs = 1000,
            rtf = 0.4,
            peakMemoryMb = 300,
            initTimeMs = 100,
            firstTokenLatencyMs = 500,
            segmentsCount = 10
        )
        
        val metrics2 = BenchmarkMetrics(
            totalTimeMs = 1200,
            rtf = 0.45,
            peakMemoryMb = 320,
            initTimeMs = 120,
            firstTokenLatencyMs = 550,
            segmentsCount = 10
        )
        
        val metrics3 = BenchmarkMetrics(
            totalTimeMs = 1100,
            rtf = 0.42,
            peakMemoryMb = 310,
            initTimeMs = 110,
            firstTokenLatencyMs = 520,
            segmentsCount = 10
        )
        
        val allMetrics = listOf(metrics1, metrics2, metrics3)
        
        val avgRtf = allMetrics.map { it.rtf }.average()
        val avgTime = allMetrics.map { it.totalTimeMs.toDouble() }.average().toLong()
        val avgMemory = allMetrics.map { it.peakMemoryMb.toDouble() }.average().toLong()
        val avgFirstToken = allMetrics.map { it.firstTokenLatencyMs.toDouble() }.average().toLong()
        
        assertEquals(0.42333, avgRtf, 0.001)
        assertEquals(1100, avgTime)
        assertEquals(310, avgMemory)
        assertEquals(523, avgFirstToken)
    }
    
    @Test
    fun testTranscribeConfigDefaults() {
        val config = TranscribeConfig()
        assertEquals("es", config.language)
        assertTrue(config.enableVad)
        assertEquals(500, config.chunkSizeMs)
        assertEquals(4, config.maxThreads)
        assertEquals(10, config.checkpointEvery)
        assertEquals(30000, config.windowSizeMs)
        assertEquals(2000, config.overlapMs)
    }
    
    @Test
    fun testSegmentCreation() {
        val segment = Segment(
            t0 = 0.0,
            t1 = 5.0,
            text = "Hola mundo"
        )
        assertEquals(0.0, segment.t0, 0.001)
        assertEquals(5.0, segment.t1, 0.001)
        assertEquals("Hola mundo", segment.text)
    }
}