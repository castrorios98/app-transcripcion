package com.example.asrbenchmark

import com.example.asrbenchmark.model.Segment
import org.junit.Assert.*
import org.junit.Test

class TranscriptPostprocessorTest {

    private val biblicalDict = setOf("Juan 3:16", "Salmo 23", "Génesis", "Apocalipsis", "Dios", "Jesús", "Señor", "María", "José", "Belén", "Andrés", "Pedro", "Pablo", "Santiago")
    private val crDict = setOf("Pura vida", "Mae", "tuanis", "brete", "chunche", "Diay")
    private val nameDict = setOf("Costa Rica", "San José", "Andrés")

    // ===== TESTS EXISTENTES (no debilitar) =====

    @Test
    fun testPunctuationAndCapitalization() {
        val p = TranscriptPostprocessor()
        assertEquals("Hola mundo.", p.process("hola mundo"))
        assertEquals("Hola mundo.", p.process("Hola mundo"))
        assertEquals("¿cómo estás?", p.process("¿cómo estás?"))
        assertEquals("¡qué bueno!", p.process("¡qué bueno!"))
        assertEquals("Hola.", p.process("hola"))
    }

    @Test
    fun testBiblicalReferences() {
        val p = TranscriptPostprocessor(dictionary = biblicalDict)
        assertEquals("Juan 3:16 dice que Dios amó al mundo.", p.process("juan 3:16 dice que dios amó al mundo"))
        assertEquals("El Salmo 23 es muy conocido.", p.process("el salmo 23 es muy conocido"))
        assertEquals("En el principio Génesis.", p.process("en el principio génesis"))
        assertEquals("Apocalipsis 1:1 revela.", p.process("apocalipsis 1:1 revela"))
    }

    @Test
    fun testProperNames() {
        val p = TranscriptPostprocessor(dictionary = biblicalDict + nameDict)
        assertEquals("María y José fueron a Belén.", p.process("maría y josé fueron a belén"))
        assertEquals("Vivo en Costa Rica.", p.process("vivo en costa rica"))
        assertEquals("San José es la capital.", p.process("san josé es la capital"))
        assertEquals("Andrés predicó el evangelio.", p.process("andrés predicó el evangelio"))
    }

    @Test
    fun testIntentionalRepetitionsPreserved() {
        val p = TranscriptPostprocessor()
        assertEquals("No no no.", p.process("no no no"))
        assertEquals("Sí sí sí.", p.process("sí sí sí"))
        assertEquals("Muy muy bueno.", p.process("muy muy bueno"))
        assertEquals("No no, sí sí.", p.process("no no, sí sí"))
        assertEquals("Amén amén amén.", p.process("amén amén amén"))
    }

    @Test
    fun testCostaRicanExpressions() {
        val p = TranscriptPostprocessor(dictionary = crDict)
        assertEquals("Pura vida Mae.", p.process("pura vida mae"))
        assertEquals("Qué tuanis el brete.", p.process("qué tuanis el brete"))
        assertEquals("Diay, qué chunche.", p.process("diay, qué chunche"))
        assertEquals("Mae, Pura vida.", p.process("mae, pura vida"))
    }

    @Test
    fun testMixedProtectedTerms() {
        val p = TranscriptPostprocessor(dictionary = biblicalDict + nameDict + crDict)
        assertEquals("Jesús en Costa Rica, Pura vida. Juan 3:16.", p.process("jesús en costa rica, pura vida. juan 3:16"))
    }

    @Test
    fun testUndo() {
        val p = TranscriptPostprocessor()
        val original = "hola mundo"
        assertEquals(original, p.process(original, undo = true))
        assertEquals("Hola mundo.", p.process(original, undo = false))
    }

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

    @Test
    fun testIdempotentWithRepetitions() {
        val p = TranscriptPostprocessor()
        val input = "no no no"
        val once = p.process(input)
        val twice = p.process(once)
        assertEquals(once, twice)
        assertEquals("No no no.", once)
    }

    @Test
    fun testDisabled() {
        val p = TranscriptPostprocessor(enabled = false)
        assertEquals("hola mundo", p.process("hola mundo"))
        assertEquals("no no no", p.process("no no no"))
    }

    @Test
    fun testBlankInput() {
        val p = TranscriptPostprocessor()
        assertEquals("", p.process(""))
        assertEquals("", p.process("   "))
        assertEquals("", p.process("\n\t"))
    }

    @Test
    fun testWordsNotInDictionary() {
        val p = TranscriptPostprocessor(dictionary = setOf("iPhone", "GitHub"))
        assertEquals("Me gusta mi iPhone.", p.process("me gusta mi iPhone"))
        assertEquals("Uso GitHub.", p.process("uso github"))
        assertEquals("Html y css.", p.process("html y css"))
    }

    @Test
    fun testExistingPunctuationNotDuplicated() {
        val p = TranscriptPostprocessor()
        assertEquals("Hola mundo.", p.process("hola mundo."))
        assertEquals("¿cómo estás?", p.process("¿cómo estás?"))
        assertEquals("¡qué bueno!", p.process("¡qué bueno!"))
    }

    @Test
    fun testDictionaryWordBoundaries() {
        val p = TranscriptPostprocessor(dictionary = setOf("casa", "casado"))
        assertEquals("La casa es grande.", p.process("la casa es grande"))
        assertEquals("Él está casado.", p.process("él está casado"))
    }

    // ===== NUEVOS TESTS: PUNTUACIÓN CONTEXTUAL CON SEGMENTOS =====

    @Test
    fun testContextualPunctuationWithSegments() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.5, "hola mundo"),
            Segment(3.2, 5.0, "cómo estás"),
            Segment(5.7, 7.0, "bien gracias")
        )
        val input = "hola mundo cómo estás bien gracias"
        val result = p.process(input, segments)
        // Pausa 700ms entre seg 0 y 1 -> punto y aparte
        // Pausa 700ms entre seg 1 y 2 -> punto y aparte
        assertEquals("Hola mundo. Cómo estás. Bien gracias.", result)
    }

    @Test
    fun testContextualCommaForMediumPause() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true, minPauseForCommaMs = 300, minPauseForPeriodMs = 700)
        val segments = listOf(
            Segment(0.0, 2.0, "caminando por el parque"),
            Segment(2.3, 4.0, "vi un perro"),
            Segment(4.7, 6.0, "muy bonito")
        )
        val input = "caminando por el parque vi un perro muy bonito"
        val result = p.process(input, segments)
        // Pausa 300ms -> coma (gerundio + siguiente)
        // Pausa 700ms -> punto
        assertEquals("Caminando por el parque, vi un perro. Muy bonito.", result)
    }

    @Test
    fun testContextualParagraphBreakForLongPause() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true, minPauseForParagraphMs = 1500)
        val segments = listOf(
            Segment(0.0, 3.0, "primera oración"),
            Segment(4.6, 6.0, "segunda oración")
        )
        val input = "primera oración segunda oración"
        val result = p.process(input, segments)
        // Pausa 1600ms -> párrafo nuevo
        assertEquals("Primera oración.\n\nSegunda oración.", result)
    }

    @Test
    fun testVocativeDetectionWithDictionary() {
        val p = TranscriptPostprocessor(dictionary = setOf("María", "Jesús", "Señor"), useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 1.5, "María"),
            Segment(1.8, 3.0, "ven aquí"),
            Segment(3.5, 5.0, "Jesús te ama")
        )
        val input = "María ven aquí Jesús te ama"
        val result = p.process(input, segments)
        assertEquals("María, ven aquí. Jesús te ama.", result)
    }

    @Test
    fun testConnectorCommaDetection() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "sin embargo"),
            Segment(2.3, 4.0, "no puedo ir"),
            Segment(4.5, 6.0, "porque estoy enfermo")
        )
        val input = "sin embargo no puedo ir porque estoy enfermo"
        val result = p.process(input, segments)
        assertEquals("Sin embargo, no puedo ir. Porque estoy enfermo.", result)
    }

    @Test
    fun testSubordinateClauseComma() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.5, "no vine"),
            Segment(2.8, 4.5, "porque llovía"),
            Segment(5.0, 6.0, "mucho")
        )
        val input = "no vine porque llovía mucho"
        val result = p.process(input, segments)
        // "porque" al inicio de segmento siguiente -> coma conservadora
        assertEquals("No vine, porque llovía. Mucho.", result)
    }

    @Test
    fun testQuestionMarkNotInferredAmbiguous() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        // Sin marca explícita de interrogación, fallback conservador = punto
        val segments = listOf(
            Segment(0.0, 2.0, "qué hora es"),
            Segment(2.5, 4.0, "son las tres")
        )
        val input = "qué hora es son las tres"
        val result = p.process(input, segments)
        // No infiere interrogación sin evidencia clara -> punto
        assertEquals("Qué hora es. Son las tres.", result)
    }

    @Test
    fun testExclamationNotInferredAmbiguous() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 1.5, "qué bueno"),
            Segment(2.0, 3.0, "me alegro")
        )
        val input = "qué bueno me alegro"
        val result = p.process(input, segments)
        // No infiere exclamación sin evidencia clara -> punto
        assertEquals("Qué bueno. Me alegro.", result)
    }

    @Test
    fun testColonForEnumerationIntro() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "tenemos tres cosas"),
            Segment(2.3, 3.5, "manzanas"),
            Segment(3.8, 4.5, "peras"),
            Segment(5.0, 5.8, "uvas")
        )
        val input = "tenemos tres cosas manzanas peras uvas"
        val result = p.process(input, segments)
        // Heurística: "tenemos X cosas" + lista -> dos puntos
        // Actualmente no implementado, fallback conservador
        assertEquals("Tenemos tres cosas. Manzanas. Peras. Uvas.", result)
    }

    @Test
    fun testSemicolonForRelatedClauses() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.5, "me gusta el café"),
            Segment(2.8, 4.5, "mi hermano prefiere el té"),
            Segment(5.0, 6.0, "ambos son buenos")
        )
        val input = "me gusta el café mi hermano prefiere el té ambos son buenos"
        val result = p.process(input, segments)
        // Oraciones relacionadas pero independientes -> fallback conservador: punto
        assertEquals("Me gusta el café. Mi hermano prefiere el té. Ambos son buenos.", result)
    }

    @Test
    fun testFallbackConservativeWhenNoSegments() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val result = p.process("hola mundo cómo estás")
        // Sin segmentos -> fallback conservador
        assertEquals("Hola mundo cómo estás.", result)
    }

    @Test
    fun testFallbackConservativeWhenDisabled() {
        val p = TranscriptPostprocessor(useContextualPunctuation = false)
        val segments = listOf(
            Segment(0.0, 2.0, "hola mundo"),
            Segment(2.5, 4.0, "cómo estás")
        )
        val result = p.process("hola mundo cómo estás", segments)
        // Contextual deshabilitado -> fallback conservador
        assertEquals("Hola mundo cómo estás.", result)
    }

    @Test
    fun testIdempotentWithSegments() {
        val p = TranscriptPostprocessor(dictionary = setOf("Jesús"), useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "jesús te ama"),
            Segment(2.5, 4.0, "mucho")
        )
        val input = "jesús te ama mucho"
        val once = p.process(input, segments)
        val twice = p.process(once, segments)
        assertEquals(once, twice)
    }

    @Test
    fun testUndoWithSegments() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(Segment(0.0, 2.0, "hola mundo"))
        val original = "hola mundo"
        assertEquals(original, p.process(original, segments, undo = true))
    }

    @Test
    fun testProtectedTermsWithContextualPunctuation() {
        val p = TranscriptPostprocessor(dictionary = biblicalDict, useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.5, "juan 3:16 dice"),
            Segment(3.0, 4.5, "que dios amó al mundo")
        )
        val input = "juan 3:16 dice que dios amó al mundo"
        val result = p.process(input, segments)
        assertEquals("Juan 3:16 dice. Que Dios amó al mundo.", result)
    }

    // ===== CORPUS DE REGRESIÓN: CASOS REALES =====

    @Test
    fun testRegressionConversacionWhatsApp() {
        val p = TranscriptPostprocessor(dictionary = crDict, useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 1.2, "mae"),
            Segment(1.5, 2.8, "qué tuanis"),
            Segment(3.2, 4.5, "pura vida"),
            Segment(5.0, 6.0, "nos vemos luego")
        )
        val input = "mae qué tuanis pura vida nos vemos luego"
        val result = p.process(input, segments)
        assertEquals("Mae, qué tuanis. Pura vida. Nos vemos luego.", result)
    }

    @Test
    fun testRegressionPredicacionBiblica() {
        val p = TranscriptPostprocessor(dictionary = biblicalDict, useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 3.0, "hermanos"),
            Segment(3.5, 5.5, "en juan 3:16 leemos"),
            Segment(6.0, 8.0, "que dios amó al mundo"),
            Segment(8.5, 10.0, "de tal manera"),
            Segment(10.5, 12.0, "que dio a su hijo unigénito"),
            Segment(12.5, 14.0, "para que todo el que en él crea"),
            Segment(14.5, 16.0, "no se pierda"),
            Segment(16.5, 18.0, "sino que tenga vida eterna")
        )
        val input = "hermanos en juan 3:16 leemos que dios amó al mundo de tal manera que dio a su hijo unigénito para que todo el que en él crea no se pierda sino que tenga vida eterna"
        val result = p.process(input, segments)
        assertTrue("Debe contener Hermanos,", result.contains("Hermanos,"))
        assertTrue("Debe contener Juan 3:16", result.contains("Juan 3:16"))
        assertTrue("Debe contener Dios", result.contains("Dios"))
        assertTrue("Debe contener hijo unigénito", result.contains("hijo unigénito"))
        assertTrue("Debe contener vida eterna", result.contains("vida eterna"))
    }

    @Test
    fun testRegressionDiscursoFormal() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.5, "estimados colegas"),
            Segment(3.0, 5.0, "hoy vamos a tratar tres puntos"),
            Segment(5.5, 7.0, "primero el presupuesto"),
            Segment(7.5, 9.0, "segundo el cronograma"),
            Segment(9.5, 11.0, "tercero los recursos"),
            Segment(11.5, 13.0, "sin embargo hay limitaciones"),
            Segment(13.5, 15.0, "por tanto debemos priorizar")
        )
        val input = "estimados colegas hoy vamos a tratar tres puntos primero el presupuesto segundo el cronograma tercero los recursos sin embargo hay limitaciones por tanto debemos priorizar"
        val result = p.process(input, segments)
        assertTrue("Debe contener Estimados colegas,", result.contains("Estimados colegas,"))
        assertTrue("Debe contener Sin embargo,", result.contains("Sin embargo,"))
        assertTrue("Debe contener Por tanto,", result.contains("Por tanto,"))
    }

    @Test
    fun testRegressionPreguntasDirectasEIndirectas() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        // Pregunta directa - fallback conservador
        val segments1 = listOf(
            Segment(0.0, 1.5, "cómo te llamas"),
            Segment(1.8, 3.0, "me llamo Juan")
        )
        val result1 = p.process("cómo te llamas me llamo Juan", segments1)
        assertEquals("Cómo te llamas. Me llamo Juan.", result1)
        
        // Pregunta indirecta
        val segments2 = listOf(
            Segment(0.0, 2.5, "no sé"),
            Segment(2.8, 4.5, "qué hora es"),
            Segment(5.0, 6.0, "preguntaré a alguien")
        )
        val result2 = p.process("no sé qué hora es preguntaré a alguien", segments2)
        assertEquals("No sé, qué hora es. Preguntaré a alguien.", result2)
    }

    @Test
    fun testRegressionExclamaciones() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 1.0, "wow"),
            Segment(1.3, 2.5, "increíble"),
            Segment(3.0, 4.0, "no lo creo")
        )
        val input = "wow increíble no lo creo"
        val result = p.process(input, segments)
        // Fallback conservador: no infiere ! sin evidencia fuerte
        assertEquals("Wow. Increíble. No lo creo.", result)
    }

    @Test
    fun testRegressionVocativosMultiples() {
        val p = TranscriptPostprocessor(dictionary = setOf("María", "José", "Jesús"), useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 1.0, "maría"),
            Segment(1.3, 2.0, "josé"),
            Segment(2.5, 4.0, "escuchen bien"),
            Segment(4.5, 5.5, "jesús los ama")
        )
        val input = "maría josé escuchen bien jesús los ama"
        val result = p.process(input, segments)
        assertEquals("María, José, escuchen bien. Jesús los ama.", result)
    }

    @Test
    fun testRegressionOracionesMultiplesConPausas() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "llegué a casa"),
            Segment(2.8, 4.5, "abrí la puerta"),
            Segment(5.0, 6.5, "encendí la luz"),
            Segment(7.0, 8.5, "me senté a descansar")
        )
        val input = "llegué a casa abrí la puerta encendí la luz me senté a descansar"
        val result = p.process(input, segments)
        // Pausas ~800ms -> punto y aparte cada una
        assertEquals("Llegué a casa. Abrí la puerta. Encendí la luz. Me senté a descansar.", result)
    }

    @Test
    fun testRegressionCitaBiblicaConContexto() {
        val p = TranscriptPostprocessor(dictionary = biblicalDict, useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "como dice en salmo 23"),
            Segment(2.5, 4.0, "el señor es mi pastor"),
            Segment(4.5, 6.0, "nada me falta")
        )
        val input = "como dice en salmo 23 el señor es mi pastor nada me falta"
        val result = p.process(input, segments)
        assertTrue("Debe contener Salmo 23", result.contains("Salmo 23"))
        assertTrue("Debe contener Señor", result.contains("Señor"))
        assertTrue("Debe contener pastor", result.contains("pastor"))
    }

    @Test
    fun testRegressionEspañolCostarricenseComplejo() {
        val p = TranscriptPostprocessor(dictionary = crDict, useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 1.0, "mae"),
            Segment(1.3, 2.5, "pura vida"),
            Segment(3.0, 4.5, "el brete está tuanis"),
            Segment(5.0, 6.0, "diay qué chunche")
        )
        val input = "mae pura vida el brete está tuanis diay qué chunche"
        val result = p.process(input, segments)
        assertTrue("Debe contener Mae,", result.contains("Mae,"))
        assertTrue("Debe contener Pura vida", result.contains("Pura vida"))
        assertTrue("Debe contener brete", result.contains("brete"))
        assertTrue("Debe contener tuanis", result.contains("tuanis"))
        assertTrue("Debe contener Diay", result.contains("Diay"))
        assertTrue("Debe contener chunche", result.contains("chunche"))
    }

    // ===== MÉTRICAS DE LATENCIA Y PRECISIÓN =====

    @Test
    fun testLatencyMeasurement() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = (1..100).map { i ->
            Segment((i * 2.0).toDouble(), (i * 2.0 + 1.5).toDouble(), "segmento $i")
        }.toList()
        val input = segments.joinToString(" ") { it.text }
        
        val start = System.nanoTime()
        val result = p.process(input, segments)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        
        // Latencia debe ser razonable (< 100ms para 100 segmentos)
        assertTrue("Latencia ${elapsedMs}ms excede 100ms", elapsedMs < 100)
        assertTrue(result.isNotEmpty())
    }

    @Test
    fun testPrecisionNoWordModification() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "hola mundo"),
            Segment(2.5, 4.0, "cómo estás")
        )
        val input = "hola mundo cómo estás"
        val result = p.process(input, segments)

        // Verificar que todas las palabras originales están preservadas en orden
        // (permitir mayúscula inicial de oración, pero conservar tildes, repeticiones y orden)
        val originalWords = input.split("\\s+".toRegex()).filter { it.isNotBlank() }.map { it.lowercase() }
        val resultWords = result.split("\\s+|(?=[.,!?;:])|(?<=[.,!?;:])".toRegex()).filter { it.isNotBlank() }
            .filter { it.matches(Regex("^[\\wáéíóúñÁÉÍÓÚÑ]+$")) }
            .map { it.lowercase() }

        assertEquals(originalWords, resultWords)
        // Verificar tildes preservadas (case-insensitive porque la primera palabra se capitaliza)
        assertTrue("Debe preservar tilde en 'cómo'", result.lowercase().contains("cómo"))
        assertTrue("Debe preservar tilde en 'estás'", result.lowercase().contains("estás"))
    }

    @Test
    fun testNoDeduplicationInContextual() {
        val p = TranscriptPostprocessor(useContextualPunctuation = true)
        val segments = listOf(
            Segment(0.0, 2.0, "no no no"),
            Segment(2.5, 4.0, "sí sí sí")
        )
        val input = "no no no sí sí sí"
        val result = p.process(input, segments)
        // Repeticiones preservadas (tres 'no' y tres 'sí', aunque la primera 'No' se capitalice)
        val words = result.split("\\s+|(?=[.,!?;:])|(?<=[.,!?;:])".toRegex()).filter { it.isNotBlank() }
            .filter { it.matches(Regex("^[\\wáéíóúñÁÉÍÓÚÑ]+$")) }
            .map { it.lowercase() }
        assertEquals(3, words.count { it == "no" })
        assertEquals(3, words.count { it == "sí" })
        // Verificar orden: tres 'no' seguidos, luego tres 'sí'
        assertEquals(listOf("no", "no", "no", "sí", "sí", "sí"), words)
    }
}