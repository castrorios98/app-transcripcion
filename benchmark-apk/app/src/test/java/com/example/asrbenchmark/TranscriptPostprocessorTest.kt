package com.example.asrbenchmark

import org.junit.Assert.*
import org.junit.Test

class TranscriptPostprocessorTest {

    // Test 1: Puntuación básica y capitalización (solo primera letra)
    @Test
    fun testPunctuationAndCapitalization() {
        val p = TranscriptPostprocessor()
        assertEquals("Hola mundo.", p.process("hola mundo"))
        assertEquals("Hola mundo.", p.process("Hola mundo"))
        assertEquals("¿cómo estás?", p.process("¿cómo estás?"))
        assertEquals("¡qué bueno!", p.process("¡qué bueno!"))
        assertEquals("Hola.", p.process("hola"))
    }

    // Test 2: Referencias bíblicas protegidas (solo términos en diccionario)
    @Test
    fun testBiblicalReferences() {
        val p = TranscriptPostprocessor(dictionary = setOf("Juan 3:16", "Salmo 23", "Génesis", "Apocalipsis", "Dios", "Jesús"))
        assertEquals("Juan 3:16 dice que Dios amó al mundo.", p.process("juan 3:16 dice que dios amó al mundo"))
        assertEquals("El Salmo 23 es muy conocido.", p.process("el salmo 23 es muy conocido"))
        assertEquals("En el principio Génesis.", p.process("en el principio génesis"))
        assertEquals("Apocalipsis 1:1 revela.", p.process("apocalipsis 1:1 revela"))
    }

    // Test 3: Nombres propios protegidos (solo términos en diccionario)
    @Test
    fun testProperNames() {
        val p = TranscriptPostprocessor(dictionary = setOf("María", "José", "Costa Rica", "San José", "Andrés", "Belén"))
        assertEquals("María y José fueron a Belén.", p.process("maría y josé fueron a belén"))
        assertEquals("Vivo en Costa Rica.", p.process("vivo en costa rica"))
        assertEquals("San José es la capital.", p.process("san josé es la capital"))
        assertEquals("Andrés predicó el evangelio.", p.process("andrés predicó el evangelio"))
    }

    // Test 4: Repeticiones intencionales preservadas (SIN deduplicación)
    @Test
    fun testIntentionalRepetitionsPreserved() {
        val p = TranscriptPostprocessor()
        // Repeticiones para énfasis deben conservarse
        assertEquals("No no no.", p.process("no no no"))
        assertEquals("Sí sí sí.", p.process("sí sí sí"))
        assertEquals("Muy muy bueno.", p.process("muy muy bueno"))
        assertEquals("No no, sí sí.", p.process("no no, sí sí"))
        assertEquals("Amén amén amén.", p.process("amén amén amén"))
    }

    // Test 5: Expresiones costarricenses protegidas (términos con mayúscula correcta en diccionario)
    @Test
    fun testCostaRicanExpressions() {
        val p = TranscriptPostprocessor(dictionary = setOf("Pura vida", "Mae", "tuanis", "brete", "chunche", "Diay"))
        assertEquals("Pura vida Mae.", p.process("pura vida mae"))
        assertEquals("Qué tuanis el brete.", p.process("qué tuanis el brete"))
        assertEquals("Diay, qué chunche.", p.process("diay, qué chunche"))
        assertEquals("Mae, Pura vida.", p.process("mae, pura vida"))
    }

    // Test 6: Combinación de términos protegidos
    @Test
    fun testMixedProtectedTerms() {
        val p = TranscriptPostprocessor(dictionary = setOf("Jesús", "Costa Rica", "Pura vida", "Juan 3:16"))
        assertEquals("Jesús en Costa Rica, Pura vida. Juan 3:16.", p.process("jesús en costa rica, pura vida. juan 3:16"))
    }

    // Test 7: Opción deshacer (undo) - retorna input original sin cambios
    @Test
    fun testUndo() {
        val p = TranscriptPostprocessor()
        val original = "hola mundo"
        assertEquals(original, p.process(original, undo = true))
        
        // Con undo=false, sí procesa
        assertEquals("Hola mundo.", p.process(original, undo = false))
    }

    // Test 8: Idempotencia
    @Test
    fun testIdempotent() {
        val p = TranscriptPostprocessor(dictionary = setOf("Jesús", "Costa Rica"))
        val input = "jesús en costa rica"
        val once = p.process(input)
        val twice = p.process(once)
        val thrice = p.process(twice)
        assertEquals(once, twice)
        assertEquals(twice, thrice)
        assertEquals("Jesús en Costa Rica.", once)
    }

    // Test 9: Idempotencia con repeticiones
    @Test
    fun testIdempotentWithRepetitions() {
        val p = TranscriptPostprocessor()
        val input = "no no no"
        val once = p.process(input)
        val twice = p.process(once)
        assertEquals(once, twice)
        assertEquals("No no no.", once)
    }

    // Test 10: Deshabilitado (enabled = false)
    @Test
    fun testDisabled() {
        val p = TranscriptPostprocessor(enabled = false)
        assertEquals("hola mundo", p.process("hola mundo"))
        assertEquals("no no no", p.process("no no no"))
    }

    // Test 11: Entrada vacía o solo espacios - retorna vacío
    @Test
    fun testBlankInput() {
        val p = TranscriptPostprocessor()
        assertEquals("", p.process(""))
        assertEquals("", p.process("   "))
        assertEquals("", p.process("\n\t"))
    }

    // Test 12: Palabras no en diccionario mantienen su forma (solo primera letra capitalizada)
    @Test
    fun testWordsNotInDictionary() {
        val p = TranscriptPostprocessor(dictionary = setOf("iPhone", "GitHub"))
        assertEquals("Me gusta mi iPhone.", p.process("me gusta mi iPhone"))
        assertEquals("Uso GitHub.", p.process("uso github"))
        // Palabras no en diccionario: solo primera letra de la frase
        assertEquals("Html y css.", p.process("html y css"))
    }

    // Test 13: Puntuación ya existente no se duplica (solo capitaliza primera letra de la cadena)
    @Test
    fun testExistingPunctuationNotDuplicated() {
        val p = TranscriptPostprocessor()
        assertEquals("Hola mundo.", p.process("hola mundo."))
        assertEquals("¿cómo estás?", p.process("¿cómo estás?"))
        assertEquals("¡qué bueno!", p.process("¡qué bueno!"))
    }

    // Test 14: Diccionario case-insensitive con límites de palabra
    @Test
    fun testDictionaryWordBoundaries() {
        val p = TranscriptPostprocessor(dictionary = setOf("casa", "casado"))
        // "casa" no debe reemplazar parte de "casado"
        assertEquals("La casa es grande.", p.process("la casa es grande"))
        assertEquals("Él está casado.", p.process("él está casado"))
    }
}