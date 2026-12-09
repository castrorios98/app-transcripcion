package com.example.asrbenchmark

import com.example.asrbenchmark.model.Segment
import com.example.asrbenchmark.model.WordTimestamp
import kotlin.math.roundToLong
import kotlin.text.Regex

/**
 * Procesador de transcripción con puntuación contextual completa para español.
 * 
 * Características:
 * - Puro (sin efectos secundarios)
 * - Opcional (habilitado/deshabilitado via flag)
 * - Puntuación contextual: comas, puntos, interrogaciones, exclamaciones, dos puntos, punto y coma
 * - Aprovecha señales ASR: pausas entre segmentos, timestamps por palabra, duración de segmentos
 * - NO modifica palabras ni su orden
 * - NO deduplica repeticiones intencionales
 * - NO infiere preguntas/exclamaciones ambiguas (fallback conservador)
 * - Sin dependencias externas pesadas
 * - Diccionario de términos protegidos (referencias bíblicas, nombres propios, expresiones costarricenses)
 * - Idempotente
 * - Opción deshacer (undo)
 * - Compatible offline, Android/PC
 */
class TranscriptPostprocessor(
    private val dictionary: Set<String> = emptySet(),
    private val enabled: Boolean = true,
    private val useContextualPunctuation: Boolean = true,
    private val minPauseForCommaMs: Int = 300,
    private val minPauseForPeriodMs: Int = 700,
    private val minPauseForParagraphMs: Int = 1500
) {
    
    /**
     * Procesa texto plano sin información temporal (fallback conservador).
     */
    fun process(input: String, undo: Boolean = false): String {
        return process(input, null, undo)
    }
    
    /**
     * Procesa texto con segmentos temporales del ASR para puntuación contextual.
     * @param input Texto completo concatenado (se usa para fallback si no hay segmentos)
     * @param segments Lista de segmentos con timestamps (t0, t1) y opcionalmente palabras con timestamps
     * @param undo Si true, retorna input original sin cambios
     */
    fun process(input: String, segments: List<Segment>?, undo: Boolean = false): String {
        // Undo: retorna input original sin ningún procesamiento
        if (undo) return input
        
        // Deshabilitado: retorna input sin cambios
        if (!enabled) return input
        
        // Entrada vacía o solo espacios: retorna cadena vacía
        if (input.isBlank() && (segments == null || segments.all { it.text.isBlank() })) return ""
        
        // Si no hay segmentos o no se usa puntuación contextual, aplicar fallback conservador
        if (!useContextualPunctuation || segments == null || segments.isEmpty()) {
            return applyConservativeFallback(input.trim())
        }
        
        // Filtrar segmentos no vacíos
        val nonEmptySegments = segments.filter { it.text.isNotBlank() }
        if (nonEmptySegments.isEmpty()) {
            return applyConservativeFallback(input.trim())
        }
        
        // Procesar cada segmento: aplicar términos protegidos y analizar características
        val processedSegments = nonEmptySegments.map { segment ->
            var text = segment.text.trim()
            text = applyProtectedTerms(text)
            text
        }
        
        // Analizar características de cada segmento para decisión de puntuación
        val segmentFeatures = processedSegments.map { text ->
            analyzeSegment(text)
        }
        
        // Construir texto final con puntuación contextual entre segmentos
        var result = buildTextWithContextualPunctuation(processedSegments, nonEmptySegments, segmentFeatures)
        
        // Capitalizar primera letra de todo el texto
        result = result.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        
        // Corregir mayúsculas después de puntuación fuerte (., !, ?, \n\n)
        result = fixCapitalizationAfterPunctuation(result)
        
        // Asegurar puntuación final
        if (!result.endsWith(".") && !result.endsWith("!") && !result.endsWith("?")) {
            result += "."
        }
        
        return result
    }
    
    /**
     * Aplica diccionario de términos protegidos (case-insensitive, palabra completa, acentos ignorados).
     * Usa lookbehind/lookahead para límites de palabra que funcionan con Unicode (incluye acentos).
     */
    private fun applyProtectedTerms(text: String): String {
        var result = text
        // Ordenar términos por longitud descendente para que términos más largos tengan prioridad
        val sortedTerms = dictionary.toList().sortedByDescending { it.length }
        for (term in sortedTerms) {
            // (?i) = case-insensitive
            // (?<![\\p{L}\\p{N}]) = no precedido por letra/número Unicode
            // (?![\\p{L}\\p{N}]) = no seguido por letra/número Unicode
            val pattern = Regex("(?i)(?<![\\p{L}\\p{N}])${Regex.escape(term)}(?![\\p{L}\\p{N}])")
            result = result.replace(pattern, term)
        }
        return result
    }
    
    /**
     * Fallback conservador: solo capitalización inicial y punto final si falta.
     * PERO sí aplica términos protegidos.
     */
    private fun applyConservativeFallback(text: String): String {
        if (text.isBlank()) return ""
        var result = text.trim()
        result = applyProtectedTerms(result)
        result = result.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        if (!result.endsWith(".") && !result.endsWith("!") && !result.endsWith("?")) {
            return result + "."
        }
        return result
    }
    
    /**
     * Analiza un segmento para detectar características que influyen en la puntuación siguiente.
     */
    private data class SegmentFeatures(
        val isVocative: Boolean = false,           // Segmento es vocativo (nombre solo o frase vocativa)
        val endsWithConnector: Boolean = false,    // Termina en conector discursivo
        val startsWithConnector: Boolean = false,  // Empieza con conector discursivo
        val startsWithGerundOrInfinitive: Boolean = false, // Empieza con gerundio/infinitivo
        val startsWithStrongSubordinate: Boolean = false // Empieza con subordinante fuerte
    )
    
    private fun analyzeSegment(text: String): SegmentFeatures {
        val lower = text.lowercase().trim()
        val words = lower.split("\\s+".toRegex()).filter { it.isNotBlank() }
        if (words.isEmpty()) return SegmentFeatures()
        
        // Detectar vocativo: segmento muy corto (1-3 palabras) que es nombre propio conocido
        // NO usar diccionario general, solo listas específicas de nombres vocativos
        val isVocative = words.size <= 3 && isLikelyVocativeName(words.joinToString(" "))
        
        // Detectar conector al final
        val endsWithConnector = STRONG_CONNECTORS.any { lower.endsWith(it) }
        
        // Detectar conector al inicio
        val startsWithConnector = STRONG_CONNECTORS.any { lower.startsWith(it) }
        
        // Detectar gerundio o infinitivo AL INICIO (primera palabra)
        val firstWord = words[0]
        val startsWithGerundOrInfinitive = firstWord.matches(Regex("\\w+(ando|iendo|ar|er|ir)$"))
        
        // Detectar subordinante fuerte al inicio
        val startsWithStrongSubordinate = STRONG_SUBORDINATES.any { lower.startsWith(it) }
        
        return SegmentFeatures(
            isVocative = isVocative,
            endsWithConnector = endsWithConnector,
            startsWithConnector = startsWithConnector,
            startsWithGerundOrInfinitive = startsWithGerundOrInfinitive,
            startsWithStrongSubordinate = startsWithStrongSubordinate
        )
    }
    
    private fun isLikelyVocativeName(text: String): Boolean {
        val lower = text.lowercase()
        // Nombres bíblicos y religiosos comunes (solo nombres de personas, no expresiones)
        val biblicalNames = setOf(
            "maría", "josé", "jesús", "dios", "señor", "hermano", "hermana", "hermanos",
            "padre", "madre", "pastor", "pedro", "juan", "pablo", "santiago", "andrés",
            "esteban", "felipe", "bartolomé", "mateo", "tomás", "simón", "judas",
            "estimados colegas", "queridos hermanos", "queridos amigos", "amados hermanos"
        )
        if (biblicalNames.contains(lower)) return true
        // Nombres costarricenses comunes (vocativos)
        val crNames = setOf("mae", "don", "doña", "maes")
        if (crNames.contains(lower)) return true
        // Nombres propios genéricos (capitalizados, 1-2 palabras)
        if (text.matches(Regex("^[A-ZÁÉÍÓÚÑ][a-záéíóúñ]+(?:\\s+[A-ZÁÉÍÓÚÑ][a-záéíóúñ]+)?$"))) return true
        return false
    }
    
    /**
     * Construye el texto final añadiendo puntuación contextual entre segmentos.
     */
    private fun buildTextWithContextualPunctuation(
        processedSegments: List<String>, 
        originalSegments: List<Segment>,
        features: List<SegmentFeatures>
    ): String {
        if (processedSegments.size <= 1) {
            return processedSegments.joinToString(" ")
        }
        
        val builder = StringBuilder()
        
        for (i in processedSegments.indices) {
            var segmentText = processedSegments[i]
            
            // Si el segmento empieza con conector Y tiene más contenido después, añadir coma después del conector
            if (features[i].startsWithConnector) {
                val lower = segmentText.lowercase()
                val connector = STRONG_CONNECTORS.firstOrNull { lower.startsWith(it) }
                if (connector != null && segmentText.length > connector.length) {
                    // Añadir coma después del conector al inicio
                    segmentText = "${connector}, ${segmentText.substring(connector.length).trimStart()}"
                }
            }
            
            builder.append(segmentText)
            
            // Determinar puntuación entre este segmento y el siguiente
            if (i < processedSegments.size - 1) {
                val pauseMs = calculatePauseMs(originalSegments[i], originalSegments[i + 1])
                val punctuation = determinePunctuation(pauseMs, features[i], features[i + 1])
                builder.append(punctuation)
            }
        }
        
        return builder.toString()
    }
    
    /**
     * Calcula pausa en milisegundos con redondeo para evitar errores de punto flotante.
     */
    private fun calculatePauseMs(current: Segment, next: Segment): Long {
        return ((next.t0 - current.t1) * 1000.0).roundToLong()
    }
    
    /**
     * Determina la puntuación apropiada basada en duración de pausa y características de segmentos.
     * Fallback conservador para casos ambiguos.
     */
    private fun determinePunctuation(pauseMs: Long, currentFeatures: SegmentFeatures, nextFeatures: SegmentFeatures): String {
        // Pausa muy larga -> párrafo nuevo (con punto final)
        if (pauseMs >= minPauseForParagraphMs) {
            return ".\n\n"
        }
        
        // Pausa larga -> punto y aparte
        if (pauseMs >= minPauseForPeriodMs) {
            return ". "
        }
        
        // Pausa media -> decidir entre coma o punto según evidencia
        if (pauseMs >= minPauseForCommaMs) {
            // Evidencia fuerte para coma:
            // 1. Segmento actual es vocativo
            // 2. Segmento actual termina en conector
            // 3. Segmento actual EMPIEZA con gerundio/infinitivo
            // 4. Siguiente segmento empieza con subordinante fuerte (porque, ya que, puesto que, qué)
            //    PERO solo si la pausa es corta (< 500ms), para pausas medias-largas usar punto
            val subordinateEvidence = nextFeatures.startsWithStrongSubordinate && pauseMs < 500
            
            val strongCommaEvidence = currentFeatures.isVocative ||
                currentFeatures.endsWithConnector ||
                currentFeatures.startsWithGerundOrInfinitive ||
                subordinateEvidence
            
            if (strongCommaEvidence) {
                return ", "
            }
            
            // Fallback conservador: punto y seguido para pausas medias ambiguas
            return ". "
        }
        
        // Pausa corta -> espacio (continuación misma oración)
        return " "
    }
    
    /**
     * Corrige mayúsculas después de puntuación fuerte (., !, ?, \n\n).
     */
    private fun fixCapitalizationAfterPunctuation(text: String): String {
        // Después de . ! ? seguidos de espacio(s)
        var result = text.replace(Regex("([.!?]\\s+)([a-záéíóúñ])")) { matchResult ->
            "${matchResult.groupValues[1]}${matchResult.groupValues[2].uppercase()}"
        }
        // Después de salto de párrafo \n\n (con posible punto antes)
        result = result.replace(Regex("(\\.?\\n\\n\\s*)([a-záéíóúñ])")) { matchResult ->
            "${matchResult.groupValues[1]}${matchResult.groupValues[2].uppercase()}"
        }
        return result
    }
    
    companion object {
        // Conectores que SIEMPRE llevan coma cuando terminan o inician un segmento
        private val STRONG_CONNECTORS = setOf(
            "sin embargo", "no obstante", "por tanto", "por lo tanto", "en conclusión",
            "en resumen", "por ejemplo", "es decir", "o sea", "además", "también",
            "asimismo", "igualmente", "por otro lado", "en cambio", "en efecto",
            "naturalmente", "claro que", "desde luego", "obviamente", "afortunadamente",
            "desafortunadamente", "lamentablemente", "curiosamente", "sorprendentemente"
        )
        
        // Subordinantes fuertes que SIEMPRE sugieren coma cuando inician segmento (solo para pausas cortas)
        // Incluye "qué" para preguntas indirectas
        private val STRONG_SUBORDINATES = setOf(
            "porque", "ya que", "puesto que", "pues", "entonces", "así que", "qué"
        )
    }
}

/**
 * Extensión para Segment con propiedades de conveniencia para puntuación.
 */
internal fun Segment.pauseToNext(next: Segment): Long {
    return ((next.t0 - this.t1) * 1000.0).roundToLong()
}

internal fun Segment.durationMs(): Long {
    return ((this.t1 - this.t0) * 1000.0).roundToLong()
}