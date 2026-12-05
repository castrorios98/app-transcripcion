# ASR-001 — Consolidación experimental (2026-12-05)
La calidad prima sobre la velocidad de entrega. No se selecciona motor sin mediciones reales.
Candidatos pendientes de verificar pesos, licencias y ejecución: Whisper Small Q5, Whisper Turbo Q5, Parakeet TDT 0.6B v3 INT8, Qwen3-ASR 0.6B INT8. Zipformer queda pendiente de un modelo español de palabras con licencia compatible.
Kilo reporta 28 pruebas y commit 7b08205; la rama kilo/asr-001 devuelve 404, no integrar ni duplicar todavía.
Gemini: 200 referencias textuales reportadas; revisar ASR-132, ASR-153, ASR-181, registro lingüístico y líneas vacías. No equivalen a corpus acústico.
Euria: entrega truncada, sin pruebas ejecutadas; no integrar. Prohibir cambios léxicos automáticos por defecto; puntuación también puede alterar sentido. Conservar literal.
Perplexity: enlaces cruzados y licencias sin confirmar; métricas externas no comparables directamente.
Primer experimento: corpus público licenciado, manifiesto con hash, referencia y partición; tres repeticiones por configuración, sin subir audio privado. Registrar errores, latencia, RTF, RAM, temperatura y batería. Mantener BENCHMARK.md como contrato.
No APK, motor elegido ni validación física todavía. No CI adicional.
