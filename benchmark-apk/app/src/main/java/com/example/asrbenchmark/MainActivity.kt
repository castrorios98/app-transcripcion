package com.example.asrbenchmark

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.asrbenchmark.databinding.ActivityMainBinding
import com.example.asrbenchmark.model.TranscribeConfig
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val benchmarkRunner by lazy { BenchmarkRunner(this) }
    private val modelDownloader by lazy { ModelDownloader(this) }
    private val resultExporter by lazy { ResultExporter(this) }
    
    private var selectedEngine = EngineType.WHISPER_CPP
    private var selectedModel = "ggml-base-q5_0.bin"
    private var selectedAudioUri: Uri? = null
    private var currentConfig = TranscribeConfig()
    private var lastBenchmarkResult: BenchmarkRunner.BenchmarkResult? = null
    
    private val pickAudioLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selectedAudioUri = uri
        val displayName = uri?.path?.substringAfterLast("/") ?: uri.toString()
        binding.tvAudioFile.text = "Audio: $displayName"
        binding.tvAudioFile.setTextColor(android.graphics.Color.BLACK)
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        setupUI()
        observeBenchmarkState()
    }
    
    private fun setupUI() {
        // Engine spinner
        val engineAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, EngineType.values())
        engineAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerEngine.adapter = engineAdapter
        binding.spinnerEngine.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedEngine = EngineType.values()[position]
                updateModelSpinner()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        
        // Model spinner
        updateModelSpinner()
        binding.spinnerModel.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedModel = parent?.getItemAtPosition(position) as String
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        
        // Audio picker
        binding.btnPickAudio.setOnClickListener {
            pickAudioLauncher.launch(arrayOf("audio/*"))
        }
        
        // Config inputs
        binding.etChunkSize.setText(currentConfig.chunkSizeMs.toString())
        binding.etWindowSize.setText(currentConfig.windowSizeMs.toString())
        binding.etOverlap.setText(currentConfig.overlapMs.toString())
        binding.etThreads.setText(currentConfig.maxThreads.toString())
        binding.etCheckpointEvery.setText(currentConfig.checkpointEvery.toString())
        
        setupTextWatcher(binding.etChunkSize) { currentConfig = currentConfig.copy(chunkSizeMs = it.toIntOrNull() ?: currentConfig.chunkSizeMs) }
        setupTextWatcher(binding.etWindowSize) { currentConfig = currentConfig.copy(windowSizeMs = it.toIntOrNull() ?: currentConfig.windowSizeMs) }
        setupTextWatcher(binding.etOverlap) { currentConfig = currentConfig.copy(overlapMs = it.toIntOrNull() ?: currentConfig.overlapMs) }
        setupTextWatcher(binding.etThreads) { currentConfig = currentConfig.copy(maxThreads = it.toIntOrNull() ?: currentConfig.maxThreads) }
        setupTextWatcher(binding.etCheckpointEvery) { currentConfig = currentConfig.copy(checkpointEvery = it.toIntOrNull() ?: currentConfig.checkpointEvery) }
        
        // Download model button
        binding.btnDownloadModel.setOnClickListener {
            downloadSelectedModel()
        }
        
        // Start benchmark button
        binding.btnStartBenchmark.setOnClickListener {
            startBenchmark()
        }
        
        // Cancel button
        binding.btnCancel.setOnClickListener {
            benchmarkRunner.cancel()
        }
        
        // Export button
        binding.btnExport.setOnClickListener {
            exportLastResult()
        }
        
        // Initially hide progress and cancel
        binding.progressBar.visibility = View.GONE
        binding.btnCancel.visibility = View.GONE
        binding.btnExport.visibility = View.GONE
    }
    
    private fun setupTextWatcher(editText: android.widget.EditText, onTextChanged: (String) -> Unit) {
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                s?.let { onTextChanged(it.toString()) }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    
    private fun updateModelSpinner() {
        val models = when (selectedEngine) {
            EngineType.WHISPER_CPP, EngineType.WHISPER_CPP_STREAMING -> 
                ModelDownloader.WHISPER_CPP_MODELS.keys.toTypedArray()
            EngineType.SHERPA_ONNX_STREAMING, EngineType.SHERPA_ONNX_OFFLINE ->
                ModelDownloader.SHERPA_ONNX_MODELS.keys.toTypedArray()
        }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, models)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerModel.adapter = adapter
        selectedModel = models.firstOrNull() ?: ""
    }
    
    private fun downloadSelectedModel() {
        binding.btnDownloadModel.isEnabled = false
        binding.tvStatus.text = "Downloading model..."
        
        val listener = object : ModelDownloader.DownloadListener {
            override fun onProgress(modelName: String, progress: Float, downloaded: Long, total: Long) {
                runOnUiThread {
                    binding.progressBar.progress = progress.toInt()
                    binding.tvStatus.text = "Downloading $modelName: ${String.format("%.1f%%", progress)}"
                }
            }
            override fun onCompleted(modelName: String, filePath: String) {
                runOnUiThread {
                    binding.progressBar.progress = 100
                    binding.tvStatus.text = "Model downloaded: $modelName"
                    binding.btnDownloadModel.isEnabled = true
                    Toast.makeText(this@MainActivity, "Model ready: $modelName", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onError(modelName: String, error: Throwable) {
                runOnUiThread {
                    binding.tvStatus.text = "Download failed: ${error.message}"
                    binding.btnDownloadModel.isEnabled = true
                    Toast.makeText(this@MainActivity, "Error: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        
        lifecycleScope.launch {
            val result = when (selectedEngine) {
                EngineType.WHISPER_CPP, EngineType.WHISPER_CPP_STREAMING ->
                    modelDownloader.ensureWhisperCppModel(selectedModel, listener)
                EngineType.SHERPA_ONNX_STREAMING, EngineType.SHERPA_ONNX_OFFLINE ->
                    modelDownloader.ensureSherpaOnnxModel(selectedModel, listener)
            }
        }
    }
    
    private fun startBenchmark() {
        if (selectedAudioUri == null) {
            Toast.makeText(this, "Please select an audio file first", Toast.LENGTH_SHORT).show()
            return
        }
        
        val audioPath = selectedAudioUri!!.path ?: return
        
        binding.btnStartBenchmark.isEnabled = false
        binding.btnCancel.visibility = View.VISIBLE
        binding.progressBar.visibility = View.VISIBLE
        binding.progressBar.progress = 0
        binding.tvStatus.text = "Starting benchmark..."
        binding.tvResults.text = ""
        binding.btnExport.visibility = View.GONE
        
        benchmarkRunner.startBenchmark(
            engineType = selectedEngine,
            modelName = selectedModel,
            audioPath = audioPath,
            config = currentConfig,
            repetitions = 3
        )
    }
    
    private fun observeBenchmarkState() {
        lifecycleScope.launch {
            benchmarkRunner.state.collect { state ->
                when (state) {
                    is BenchmarkRunner.BenchmarkState.Idle -> {
                        binding.tvStatus.text = "Idle"
                        binding.progressBar.visibility = View.GONE
                        binding.btnCancel.visibility = View.GONE
                        binding.btnStartBenchmark.isEnabled = true
                    }
                    is BenchmarkRunner.BenchmarkState.Initializing -> {
                        binding.tvStatus.text = "Initializing ${state.engineName}..."
                    }
                    is BenchmarkRunner.BenchmarkState.Running -> {
                        val p = state.progress
                        binding.progressBar.progress = p.percent.toInt()
                        binding.tvStatus.text = String.format(
                            "Running: %.1f%% | Seg %d | RTF %.2f | ETA %.0fs",
                            p.percent, p.segmentIndex, p.rtf, p.etaSec
                        )
                    }
                    is BenchmarkRunner.BenchmarkState.Completed -> {
                        binding.tvStatus.text = "Completed!"
                        binding.progressBar.progress = 100
                        binding.btnCancel.visibility = View.GONE
                        binding.btnStartBenchmark.isEnabled = true
                        binding.btnExport.visibility = View.VISIBLE
                        displayResults(state.result)
                    }
                    is BenchmarkRunner.BenchmarkState.Failed -> {
                        binding.tvStatus.text = "Failed: ${state.error}"
                        binding.progressBar.visibility = View.GONE
                        binding.btnCancel.visibility = View.GONE
                        binding.btnStartBenchmark.isEnabled = true
                        Toast.makeText(this@MainActivity, "Benchmark failed: ${state.error}", Toast.LENGTH_LONG).show()
                    }
                    is BenchmarkRunner.BenchmarkState.Cancelled -> {
                        binding.tvStatus.text = "Cancelled"
                        binding.progressBar.visibility = View.GONE
                        binding.btnCancel.visibility = View.GONE
                        binding.btnStartBenchmark.isEnabled = true
                        if (state.checkpoint != null) {
                            binding.tvStatus.text = "Cancelled (checkpoint saved)"
                        }
                    }
                }
            }
        }
    }
    
    private fun displayResults(result: BenchmarkRunner.BenchmarkResult) {
        val m = result.transcribeResult.metrics
        
        val sb = StringBuilder()
        sb.appendLine("=== BENCHMARK RESULT ===")
        sb.appendLine("Engine: ${result.engineName}")
        sb.appendLine("Model: ${result.modelName}")
        sb.appendLine("Repetitions: ${result.repetitions.size}")
        sb.appendLine("")
        sb.appendLine("Aggregate Metrics:")
        sb.appendLine("  Total Time: ${m.totalTimeMs} ms")
        sb.appendLine("  RTF: ${String.format("%.3f", m.rtf)}")
        sb.appendLine("  Peak Memory: ${m.peakMemoryMb} MB")
        sb.appendLine("  First Token Latency: ${m.firstTokenLatencyMs} ms")
        sb.appendLine("  Segments: ${m.segmentsCount}")
        sb.appendLine("")
        sb.appendLine("Per-Repetition:")
        result.repetitions.forEachIndexed { idx, rep ->
            sb.appendLine("  Rep ${idx + 1}: ${rep.metrics.totalTimeMs}ms, RTF=${String.format("%.3f", rep.metrics.rtf)}, Mem=${rep.metrics.peakMemoryMb}MB")
        }
        sb.appendLine("")
        sb.appendLine("Transcription (first rep):")
        sb.appendLine(result.transcribeResult.fullText.take(500))
        if (result.transcribeResult.fullText.length > 500) sb.appendLine("... (truncated)")
        
        binding.tvResults.text = sb.toString()
        
        // Store for export
        lastBenchmarkResult = result
    }
    
    private fun exportLastResult() {
        lastBenchmarkResult?.let { result ->
            lifecycleScope.launch {
                val exportResult = resultExporter.exportBenchmarkResult(result)
                if (exportResult.isSuccess) {
                    val file = exportResult.getOrThrow()
                    val shareIntent = resultExporter.shareResult(file)
                    startActivity(Intent.createChooser(shareIntent, "Export benchmark results"))
                } else {
                    Toast.makeText(this@MainActivity, "Export failed: ${exportResult.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}