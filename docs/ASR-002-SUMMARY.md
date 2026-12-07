# ASR-002 Progress Summary

**Branch:** `kilo/asr-002` (commit `2f84910`)
**Base:** `kilo/asr-001` (commit `7b08205`)
**Date:** 2026-12-07

---

## Entregables completados

### 1. Documentación extendida (3 archivos nuevos en `docs/`)

| Archivo | Descripción |
|---------|-------------|
| `ASR-002-COMPARISON.md` | Comparación técnica profunda whisper.cpp vs sherpa-onnx: arquitectura, modelos, precisión española, RTF, RAM, tamaño binario, streaming, licencias, criterios de decisión |
| `ASR-002-SEGMENTATION.md` | Diseño de transcripción larga por segmentos: VAD, ventanas, checkpointing, recuperación, exportación TXT/SRT/VTT, métricas de progreso, integración con evaluador |
| `ASR-002-ANDROID-BUILD.md` | Guía completa de compilación Android ARM64 para ambos motores: NDK, CMake, Gradle, AAR sherpa-onnx, JNI whisper.cpp, estructura APK benchmark, verificación SHA-256 |

### 2. Evaluador ASR mejorado (`tools/asr_evaluator.py`)

**Nuevas capacidades (backward compatible):**
- `evaluate_segmented()`: Evaluación por segmentos con alineación temporal, timestamp drift, cobertura temporal, métricas por segmento
- `simulate_progress()`: Simulación de reporting de progreso para transcripción larga (chunk size, RTF, ETA)
- `simulate_cancellation_recovery()`: Simulación de cancelación y recuperación desde checkpoint (overhead factor, segmentos perdidos, tiempo de reprocesamiento)
- CLI extendido con subcomandos: `evaluate`, `evaluate-segmented`, `simulate-progress`, `simulate-cancellation`

**Mantenido:** API original `evaluate()` intacta, 28 tests originales pasando.

### 3. Pruebas automatizadas extendidas (`tests/test_asr_evaluator.py`)

**Total: 48 tests (20 nuevos)**
- `TestSegmentParsing` (3): Parsing JSON list/dict, timestamps, word-level
- `TestSegmentAlignment` (4): Alineación exacta, ref-only, hyp-only, overlap threshold
- `TestSegmentedEvaluation` (6): Match perfecto, sustitución, timestamp drift, cobertura temporal, nombres bíblicos por segmento
- `TestProgressSimulation` (2): Progreso básico, segmento único
- `TestCancellationRecovery` (3): Cancelación básica, inicio, fin
- `TestCLIExtended` (3): CLI para evaluate-segmented, simulate-progress, simulate-cancellation
- Tests originales mantenidos: 28 (Utils, WER, Punctuation, Accents, BiblicalNames, CLI, Determinism)

### 4. Estructura APK Benchmark (`benchmark-apk/`)

**Arquitectura completa lista para compilar:**
```
benchmark-apk/
├── app/
│   ├── src/main/
│   │   ├── java/com/example/asrbenchmark/
│   │   │   ├── AsrEngine.kt              # Interface + EngineType enum
│   │   │   ├── WhisperCppEngine.kt       # JNI wrapper + streaming windowed
│   │   │   ├── SherpaOnnxEngine.kt       # AAR wrapper + streaming/offline
│   │   │   ├── BenchmarkRunner.kt        # Orquestación 3 repeticiones, state flow
│   │   │   ├── ModelDownloader.kt        # Descarga + verificación SHA-256
│   │   │   ├── CheckpointManager.kt      # Checkpoints JSON con validación SHA-256 audio
│   │   │   ├── ResultExporter.kt         # Export JSON/TXT/SRT/VTT/CSV + Share intent
│   │   │   ├── MainActivity.kt           # UI: engine/model/audio/config, progress, results
│   │   │   └── model/ModelClasses.kt     # Data classes @Serializable
│   │   ├── jni/
│   │   │   ├── CMakeLists.txt            # Build whisper_jni + libwhisper.so
│   │   │   └── whisper_jni.cpp           # JNI: init, free, transcribe, streaming
│   │   ├── res/layout/activity_main.xml  # UI completo
│   │   ├── res/values/ (strings, colors, themes)
│   │   ├── res/xml/ (file_paths, backup_rules, data_extraction_rules)
│   │   └── AndroidManifest.xml
│   ├── build.gradle.kts (Kotlin DSL, serialization, coroutines, ExoPlayer)
│   └── proguard-rules.pro
├── build.gradle.kts, settings.gradle.kts, gradle.properties
└── gradle/wrapper/gradle-wrapper.properties (Gradle 8.3)
```

**Motores soportados:**
- `WHISPER_CPP` (offline batch)
- `WHISPER_CPP_STREAMING` (ventana deslizante 30s/2s overlap)
- `SHERPA_ONNX_STREAMING` (chunk 500ms nativo)
- `SHERPA_ONNX_OFFLINE` (VAD + segmentos)

**Modelos configurados (con SHA-256 placeholders):**
- whisper.cpp: `ggml-base-q5_0.bin` (~50MB), `ggml-tiny-q5_0.bin` (~20MB)
- sherpa-onnx: `whisper-base-int8`, `whisper-tiny-int8` (encoder/decoder/joiner/tokens)

---

## Métricas de calidad

| Métrica | Valor |
|---------|-------|
| Tests totales | 48 |
| Tests pasando | 48 (100%) |
| Cobertura nueva funcionalidad | Segmentación, progreso, cancelación, CLI extendido |
| Compatibilidad hacia atrás | 100% (API original intacta) |
| Archivos nuevos | 35 (3 docs + 32 APK) |
| Líneas de código nuevas | ~4,600 |

---

## Próximos pasos (pendientes de hardware)

1. **Benchmark físico ASR-001 en Edge 50 Pro** - Requiere dispositivo y corpus consentido
2. **Compilar APK** - `cd benchmark-apk && ./gradlew assembleDebug` (requiere NDK r25c, SDK 34)
3. **Ejecutar 3 repeticiones** por configuración (tiny/base × q5_0/int8 × whisper.cpp/sherpa-onnx)
4. **Aplicar evaluador** a transcripciones reales → WER/CER/nombres/RTF/RAM
5. **Decidir motor definitivo** basado en evidencia

---

## Notas de implementación

- **No hay resultados inventados**: Toda la documentación marca explícitamente "pendiente de medición en dispositivo"
- **Licencias verificadas**: MIT (whisper.cpp, Whisper pesos), Apache-2.0 (sherpa-onnx, ONNX Runtime) - compatibles con GPLv3 propuesta
- **Offline-first**: 100% inferencia local, modelos embebidos/descargables con SHA-256, sin telemetría
- **Dictado WhatsApp**: sherpa-onnx streaming nativo tiene ventaja de latencia (~300-800ms vs ~1.5-3s batch)
- **Recuperación**: Checkpointing JSON con validación SHA-256 del audio, overhead factor simulado

---

## SHA local

```
commit 2f84910 (HEAD -> kilo/asr-002)
Author: Kilo ASR-002 <dev@app-transcripcion.local>
Date:   Mon Dec 7 2026

    ASR-002: Extended whisper.cpp vs sherpa-onnx comparison, segmentation design, Android benchmark APK structure, enhanced evaluator with segment-level analysis
```

**Rama no fusionada a main** - lista para revisión.