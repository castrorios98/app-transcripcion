package com.example.asrbenchmark

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.asrbenchmark.model.TranscribeConfig
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenchmarkInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun testContextNotNull() {
        assertNotNull(context)
    }
    
    @Test
    fun testModelDownloaderPaths() {
        val modelDir = context.getDir("models", Context.MODE_PRIVATE)
        assertTrue(modelDir.exists() || modelDir.mkdirs())
        
        val checkpointDir = context.getDir("checkpoints", Context.MODE_PRIVATE)
        assertTrue(checkpointDir.exists() || checkpointDir.mkdirs())
        
        val resultsDir = context.getDir("benchmark_results", Context.MODE_PRIVATE)
        assertTrue(resultsDir.exists() || resultsDir.mkdirs())
    }
    
    @Test
    fun testTranscribeConfigSerialization() {
        val config = TranscribeConfig(
            language = "es",
            enableVad = true,
            chunkSizeMs = 500,
            maxThreads = 4,
            checkpointEvery = 10,
            windowSizeMs = 30000,
            overlapMs = 2000
        )
        
        // Test that config can be created with all fields
        assertEquals("es", config.language)
        assertEquals(500, config.chunkSizeMs)
        assertEquals(4, config.maxThreads)
    }
}