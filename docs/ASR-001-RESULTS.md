# ASR-001 — Resultados reales y limitaciones

## Resultado: ejecutado

- Rama: `kilo/asr-001` (no fusionada a `main`).
- Documentación leída y usada como base: README.md, AGENTS.md, docs/BENCHMARK.md, docs/DECISIONS.md, docs/ARCHITECTURE.md, docs/ROADMAP.md.
- Comparativa documental whisper.cpp vs sherpa-onnx para Android ARM64 (docs/ASR-001-COMPARISON.md).
- Catálogo de modelos multilingües con versión, licencia, tamaño, cuantización y soporte de español (docs/ASR-001-MODELS.md).
- Evaluador reproducible en Python, sin dependencias externas: tools/asr_evaluator.py (WER, CER, errores en nombres bíblicos).
- Pruebas automatizadas: tests/test_asr_evaluator.py (28 pruebas, todas pasando). Casos: acentos, puntuación, omisiones, sustituciones, inserciones, silencios (hipótesis vacía / referencia vacía / ambas vacías) y nombres bíblicos.

## Resultado: NO ejecutado (pendiente)

- Benchmark ASR-001 sobre el Motorola Edge 50 Pro físico. No se dispone del dispositivo.
- Transcripción de audio real. No se usan grabaciones privadas ni públicas descargadas; no hay corpus de audio en este hito.
- Medición de WER/CER reales sobre audio hablado en español.
- Medición de latencia primera hipótesis, factor tiempo real, RAM, temperatura y batería.
- Comparativa empírica whisper.cpp vs sherpa-onnx sobre el dispositivo de referencia.
- Selección definitiva del motor ASR.

## Métricas

No se inventan métricas. Todos los valores de tamaño (MiB/GiB) en docs/ASR-001-MODELS.md provienen de whisper.cpp/models/README.md (verificado). Los demás tamaños (sherpa-onnx) se indican como "a verificar en release/HF" y no se citan como ciertos. No hay WER/CER/latencia/RAM medidos en este hito.

## Limitaciones del evaluador

- Opera sobre texto (referencia e hipótesis ya transcritas). No decodifica audio ni integra ningún motor ASR.
- WER = (sustituciones + eliminaciones + inserciones) / palabras de referencia. CER = distancia de edición por carácter / caracteres de referencia (espacios incluidos).
- El desglose supresión/eliminación/inserción depende de un desempate determinista en el alineamiento; la suma total (distancia de Levenshtein) es invariante, el desglose individual puede variar con otro criterio de desempate.
- Los nombres bíblicos se detectan por token exacto (tras normalización) contra una lista configurable (por defecto formas en español). No maneja fonética ni variantes de nombre.
- Los acentos se tratan como caracteres distintos a menos que se active `--strip-accents`.
- Determinista: sin red, sin audio, sin aleatoriedad. Reproducible ejecutando el mismo par de archivos de texto.

## Limitaciones de la comparación

- Basada en documentación pública de los repositorios (whisper.cpp, sherpa-onnx) y releases, no en ejecución sobre el Edge 50 Pro.
- Versiones de modelo y licencia de pesos sujetas a cambio upstream; verificar antes de integrar.
- GPLv3 propuesta para el proyecto no confirmada; verificar compatibilidad con MIT/Apache-2.0 de motores y modelos antes de vincular.

## Próximos pasos (pendientes)

1. Conseguir acceso al Motorola Edge 50 Pro y un corpus de audio consentido/público con licencia (español costarricense, acentos, nombres bíblicos, ruido, eco, silencios, audio largo), separado en ajuste/evaluación.
2. Compilar whisper.cpp y sherpa-onnx para arm64-v8a en el dispositivo.
3. Ejecutar benchmark tres veces por configuración (BENCHMARK.md) y registrar WER, CER, nombres, latencia, factor tiempo real, RAM, temperatura, batería.
4. Aplicar el evaluador a las transcripciones reales y comparar motores sin seleccionar definitivamente hasta tener evidencia.
5. Documentar decisión justificada o compromisos si ninguna opción cumple las metas orientativas (WER <= 5% dictado limpio, p95 <= 2 s tras pausa, factor tiempo real <= 1).
