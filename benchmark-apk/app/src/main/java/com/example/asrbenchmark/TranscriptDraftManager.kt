package com.example.asrbenchmark

import android.content.Context
import java.io.File
import java.security.MessageDigest

class TranscriptDraftManager(private val context: Context) {
    private val draftFile = File(context.filesDir, "transcript_draft.txt")
    private val hashFile = File(context.filesDir, "transcript_draft.sha256")

    fun saveDraft(text: String) {
        val hash = sha256(text)
        if (hashFile.exists() && hashFile.readText() == hash) return
        draftFile.writeText(text)
        hashFile.writeText(hash)
    }

    fun loadDraft(): String? = if (draftFile.exists()) draftFile.readText() else null

    fun clear() {
        draftFile.delete()
        hashFile.delete()
    }

    fun hasDraft(): Boolean = draftFile.exists()

    private fun sha256(s: String): String {
        val d = MessageDigest.getInstance("SHA-256")
        return d.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
