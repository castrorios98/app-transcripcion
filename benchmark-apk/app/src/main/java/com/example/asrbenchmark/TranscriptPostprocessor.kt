package com.example.asrbenchmark

class TranscriptPostprocessor(
    private val dictionary: Set<String> = emptySet(),
    private val enabled: Boolean = true
) {
    fun process(input: String, undo: Boolean = false): String {
        if (!enabled || undo || input.isBlank()) return input
        var text = input.trim()

        val words = text.split(Regex("\\s+")).toMutableList()
        val cleaned = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            cleaned.add(words[i])
            var j = i + 1
            while (j < words.size && words[j].equals(words[i], ignoreCase = true)) j++
            val run = j - i
            if (run >= 3) {
                cleaned.add(words[i])
            } else if (run == 2) {
                cleaned.add(words[i])
            }
            i = j
        }
        text = cleaned.joinToString(" ")

        text = text.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

        if (!text.endsWith(".") && !text.endsWith("!") && !text.endsWith("?")) text += "."

        for (term in dictionary) {
            text = text.replace(term.lowercase(), term, ignoreCase = true)
        }

        return text
    }
}
