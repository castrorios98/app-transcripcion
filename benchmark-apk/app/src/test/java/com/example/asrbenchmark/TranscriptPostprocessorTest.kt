package com.example.asrbenchmark

import org.junit.Assert.*
import org.junit.Test

class TranscriptPostprocessorTest {
    @Test
    fun testPunctuationAndCapitalization() {
        val p = TranscriptPostprocessor()
        assertEquals("Hola mundo.", p.process("hola mundo"))
    }

    @Test
    fun testDictionary() {
        val p = TranscriptPostprocessor(dictionary = setOf("Jesús", "Costa Rica"))
        assertEquals("Jesús en Costa Rica.", p.process("jesús en costa rica"))
    }

    @Test
    fun testIntentionalRepeatPreserved() {
        val p = TranscriptPostprocessor()
        val out = p.process("no no, sí sí")
        assertTrue(out.contains("no no"))
    }

    @Test
    fun testUndo() {
        val p = TranscriptPostprocessor()
        val original = "hola mundo"
        assertEquals(original, p.process(original, undo = true))
    }

    @Test
    fun testIdempotent() {
        val p = TranscriptPostprocessor()
        val once = p.process("hola mundo")
        val twice = p.process(once)
        assertEquals(once, twice)
    }
}
