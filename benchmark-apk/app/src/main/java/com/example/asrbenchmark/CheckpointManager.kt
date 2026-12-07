package com.example.asrbenchmark

import android.content.Context
import android.util.Log
import com.example.asrbenchmark.model.Checkpoint
import com.example.asrbenchmark.model.CheckpointProgress
import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.TranscribeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CheckpointManager(private val context: Context) {
    companion object {
        private const val TAG = "CheckpointManager"
        private const val CHECKPOINT_DIR = "checkpoints"
        private const val CHECKPOINT_VERSION = 1
    }
    
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    
    private val checkpointDir: File by lazy {
        File(context.filesDir, CHECKPOINT_DIR).apply { mkdirs() }
    }
    
    suspend fun saveCheckpoint(
        audioPath: String,
        engine: String,
        model: String,
        config: TranscribeConfig,
        processedSegments: Int,
        totalSegments: Int,
        lastTimestampSec: Double,
        percent: Double,
        results: List<Segment>
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val sha256 = computeFileSha256(audioPath)
            
            val checkpoint = Checkpoint(
                version = CHECKPOINT_VERSION,
                audioPath = audioPath,
                audioDurationSec = getAudioDuration(audioPath),
                engine = engine,
                model = model,
                config = config,
                progress = CheckpointProgress(
                    processedSegments = processedSegments,
                    totalSegments = totalSegments,
                    lastTimestampSec = lastTimestampSec,
                    percent = percent
                ),
                results = results,
                sha256Audio = sha256,
                createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())
            )
            
            val fileName = "checkpoint_${System.currentTimeMillis()}.json"
            val file = File(checkpointDir, fileName)
            
            val content = json.encodeToString(checkpoint)
            FileOutputStream(file).use { it.write(content.toByteArray()) }
            
            // Clean old checkpoints (keep last 10)
            cleanOldCheckpoints()
            
            Log.i(TAG, "Checkpoint saved: $fileName")
            Result.success(file)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save checkpoint", e)
            Result.failure(e)
        }
    }
    
    suspend fun loadLatestCheckpoint(audioPath: String): Result<Checkpoint> = withContext(Dispatchers.IO) {
        try {
            val files = checkpointDir.listFiles { _, name -> name.startsWith("checkpoint_") && name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }
                ?: return@withContext Result.failure(RuntimeException("No checkpoints found"))
            
            for (file in files) {
                val content = FileInputStream(file).readBytes().decodeToString()
                val checkpoint = json.decodeFromString<Checkpoint>(content)
                
                // Verify audio file hasn't changed
                if (checkpoint.audioPath == audioPath) {
                    val currentSha256 = computeFileSha256(audioPath)
                    if (currentSha256 == checkpoint.sha256Audio) {
                        Log.i(TAG, "Valid checkpoint found: ${file.name}")
                        return@withContext Result.success(checkpoint)
                    } else {
                        Log.w(TAG, "Audio file changed, skipping checkpoint: ${file.name}")
                    }
                }
            }
            
            Result.failure(RuntimeException("No valid checkpoint for audio: $audioPath"))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load checkpoint", e)
            Result.failure(e)
        }
    }
    
    suspend fun deleteCheckpointsForAudio(audioPath: String) = withContext(Dispatchers.IO) {
        val files = checkpointDir.listFiles { _, name -> name.startsWith("checkpoint_") && name.endsWith(".json") }
        files?.forEach { file ->
            try {
                val content = FileInputStream(file).readBytes().decodeToString()
                val checkpoint = json.decodeFromString<Checkpoint>(content)
                if (checkpoint.audioPath == audioPath) {
                    file.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error checking checkpoint ${file.name}", e)
            }
        }
    }
    
    private fun cleanOldCheckpoints() {
        val files = checkpointDir.listFiles { _, name -> name.startsWith("checkpoint_") && name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
        files?.drop(10)?.forEach { it.delete() }
    }
    
    private fun computeFileSha256(path: String): String {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val fis = FileInputStream(path)
            val buffer = ByteArray(8192)
            var read: Int
            while (fis.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
            fis.close()
            return digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            Log.e(TAG, "SHA-256 computation failed", e)
            return ""
        }
    }
    
    private fun getAudioDuration(path: String): Double {
        // Estimate from file size (16-bit PCM 16kHz mono = 32KB/s)
        return File(path).length() / 32000.0
    }
}