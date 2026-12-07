package com.example.asrbenchmark

import android.content.Context
import android.util.Log
import com.example.asrbenchmark.model.ModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest

class ModelDownloader(private val context: Context) {
    companion object {
        private const val TAG = "ModelDownloader"
        
        // Model specifications with SHA-256 hashes (to be verified from official sources)
        val WHISPER_CPP_MODELS = mapOf(
            "ggml-base-q5_0.bin" to ModelSpec(
                name = "whisper-base-q5_0",
                url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_0.bin",
                sha256 = "VERIFY_FROM_SOURCE", // TODO: Update with actual hash
                destination = "models/ggml-base-q5_0.bin",
                license = "MIT (OpenAI)",
                sizeBytes = 52_000_000L
            ),
            "ggml-tiny-q5_0.bin" to ModelSpec(
                name = "whisper-tiny-q5_0",
                url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_0.bin",
                sha256 = "VERIFY_FROM_SOURCE",
                destination = "models/ggml-tiny-q5_0.bin",
                license = "MIT (OpenAI)",
                sizeBytes = 20_000_000L
            )
        )
        
        val SHERPA_ONNX_MODELS = mapOf(
            "whisper-base-int8" to listOf(
                ModelSpec("encoder", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/encoder.onnx", "VERIFY_FROM_SOURCE", "models/whisper-base-int8/encoder.onnx", "MIT", 45_000_000L),
                ModelSpec("decoder", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/decoder.onnx", "VERIFY_FROM_SOURCE", "models/whisper-base-int8/decoder.onnx", "MIT", 15_000_000L),
                ModelSpec("joiner", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/joiner.onnx", "VERIFY_FROM_SOURCE", "models/whisper-base-int8/joiner.onnx", "MIT", 5_000_000L),
                ModelSpec("tokens", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/tokens.txt", "VERIFY_FROM_SOURCE", "models/whisper-base-int8/tokens.txt", "MIT", 50_000L)
            ),
            "whisper-tiny-int8" to listOf(
                ModelSpec("encoder", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny-int8/resolve/main/encoder.onnx", "VERIFY_FROM_SOURCE", "models/whisper-tiny-int8/encoder.onnx", "MIT", 20_000_000L),
                ModelSpec("decoder", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny-int8/resolve/main/decoder.onnx", "VERIFY_FROM_SOURCE", "models/whisper-tiny-int8/decoder.onnx", "MIT", 8_000_000L),
                ModelSpec("joiner", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny-int8/resolve/main/joiner.onnx", "VERIFY_FROM_SOURCE", "models/whisper-tiny-int8/joiner.onnx", "MIT", 3_000_000L),
                ModelSpec("tokens", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny-int8/resolve/main/tokens.txt", "VERIFY_FROM_SOURCE", "models/whisper-tiny-int8/tokens.txt", "MIT", 50_000L)
            )
        )
    }
    
    interface DownloadListener {
        fun onProgress(modelName: String, progress: Float, downloadedBytes: Long, totalBytes: Long)
        fun onCompleted(modelName: String, filePath: String)
        fun onError(modelName: String, error: Throwable)
    }
    
    suspend fun ensureWhisperCppModel(modelName: String, listener: DownloadListener): Result<File> = withContext(Dispatchers.IO) {
        val spec = WHISPER_CPP_MODELS[modelName] ?: return@withContext Result.failure(
            IllegalArgumentException("Unknown model: $modelName")
        )
        
        val destFile = File(context.filesDir, spec.destination)
        if (destFile.exists() && verifySha256(destFile, spec.sha256)) {
            Log.i(TAG, "Model already exists and verified: $modelName")
            return@withContext Result.success(destFile)
        }
        
        return@withContext downloadModel(spec, destFile, listener)
    }
    
    suspend fun ensureSherpaOnnxModel(modelName: String, listener: DownloadListener): Result<File> = withContext(Dispatchers.IO) {
        val specs = SHERPA_ONNX_MODELS[modelName] ?: return@withContext Result.failure(
            IllegalArgumentException("Unknown model: $modelName")
        )
        
        val modelDir = File(context.filesDir, "models/$modelName")
        var allExist = true
        for (spec in specs) {
            val file = File(modelDir, spec.destination.substringAfterLast("/"))
            if (!file.exists() || !verifySha256(file, spec.sha256)) {
                allExist = false
                break
            }
        }
        
        if (allExist) {
            Log.i(TAG, "Sherpa-onnx model already exists: $modelName")
            return@withContext Result.success(modelDir)
        }
        
        // Download all files
        for (spec in specs) {
            val file = File(modelDir, spec.destination.substringAfterLast("/"))
            val result = downloadModel(spec, file, listener)
            if (result.isFailure) {
                return@withContext result
            }
        }
        
        Result.success(modelDir)
    }
    
    private suspend fun downloadModel(
        spec: ModelSpec,
        destFile: File,
        listener: DownloadListener
    ): Result<File> = withContext(Dispatchers.IO) {
        destFile.parentFile?.mkdirs()
        
        try {
            val url = URL(spec.url)
            val connection = url.openConnection()
            connection.connect()
            
            val totalSize = connection.contentLengthLong
            val input = connection.getInputStream()
            val output = FileOutputStream(destFile)
            
            val buffer = ByteArray(8192)
            var downloaded = 0L
            
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                
                output.write(buffer, 0, read)
                downloaded += read
                
                val progress = if (totalSize > 0) downloaded.toFloat() / totalSize * 100 else 0f
                listener.onProgress(spec.name, progress, downloaded, totalSize)
            }
            
            output.flush()
            output.close()
            input.close()
            
            // Verify SHA-256
            if (!verifySha256(destFile, spec.sha256)) {
                destFile.delete()
                return@withContext Result.failure(
                    RuntimeException("SHA-256 verification failed for ${spec.name}")
                )
            }
            
            listener.onCompleted(spec.name, destFile.absolutePath)
            Result.success(destFile)
        } catch (e: Exception) {
            destFile.delete()
            listener.onError(spec.name, e)
            Result.failure(e)
        }
    }
    
    private fun verifySha256(file: File, expectedSha256: String): Boolean {
        if (expectedSha256 == "VERIFY_FROM_SOURCE") {
            Log.w(TAG, "SHA-256 not configured, skipping verification for ${file.name}")
            return true
        }
        
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val fis = java.io.FileInputStream(file)
            val buffer = ByteArray(8192)
            var read: Int
            while (fis.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
            fis.close()
            
            val bytes = digest.digest()
            val actual = bytes.joinToString("") { "%02x".format(it) }
            return actual.equals(expectedSha256, ignoreCase = true)
        } catch (e: Exception) {
            Log.e(TAG, "SHA-256 verification error", e)
            return false
        }
    }
}