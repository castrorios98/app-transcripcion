package com.example.asrbenchmark

import kotlin.text.Regex
import kotlin.text.RegexOption

/**
 * Procesador de transcripción conservador y opcional para español.
 * 
 * Características:
 * - Puro (sin efectos secundarios)
 * - Opcional (habilitado/deshabilitado via flag)
 * - Conservador: solo añade puntuación mínima (capitalización inicial, punto final si falta)
 * - NO modifica palabras ni su orden
 * - NO deduplica
 * - NO infiere preguntas
 * - Sin dependencias externas
 * - Diccionario de términos protegidos (referencias bíblicas, nombres propios, expresiones costarricenses)
 * - Idempotente
 * - Opción deshacer (undo)
 */
class TranscriptPostprocessor(
    private val dictionary: Set<String> = emptySet(),
    private val enabled: Boolean = true
) {
    fun process(input: String, undo: Boolean = false): String {
        // Undo: retorna input original sin ningún procesamiento
        if (undo) return input
        
        // Deshabilitado: retorna input sin cambios
        if (!enabled) return input
        
        // Entrada vacía o solo espacios: retorna cadena vacía
        if (input.isBlank()) return ""
        
        var text = input.trim()

        // Capitalizar primera letra si es minúscula
        text = text.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

        // Añadir punto final si no tiene puntuación de cierre
        if (!text.endsWith(".") && !text.endsWith("!") && !text.endsWith("?")) {
            text += "."
        }

        // Aplicar diccionario de términos protegidos (case-insensitive, palabra completa)
        for (term in dictionary) {
            val pattern = Regex("\\b${Regex.escape(term.toLowerCase())}\\b", RegexOption.IGNORE_CASE)
            text = text.replace(pattern, term)
        }

        return text
    }
}